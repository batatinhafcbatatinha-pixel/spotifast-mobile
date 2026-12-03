//! The process-wide state: the async runtime, the HTTP client, the two
//! Spotify grants and the playback engine.

use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use anyhow::{Context, Result, anyhow, bail};
use serde::Serialize;
use tokio::sync::{oneshot, watch};

use crate::api_cache::{self, ApiCache};
use crate::auth::{self, Grant, StoredToken};
use crate::engine::{Command, Engine};
use crate::pacing::{Coalescer, Pacer};

const API_BASE: &str = "https://api.spotify.com/v1";

static CORE: OnceLock<Core> = OnceLock::new();

pub struct Core {
    rt: tokio::runtime::Runtime,
    http: reqwest::Client,
    data_dir: PathBuf,
    cache_dir: PathBuf,
    web: tokio::sync::Mutex<Option<StoredToken>>,
    /// The playback grant's access token between the browser and the first
    /// connection, which turns it into reusable credentials in librespot's
    /// cache.
    playback_token: Arc<Mutex<Option<String>>>,
    /// Cancels the sign-in waiting for the browser. Kept apart from its
    /// result, which `await_login` holds while it waits.
    login_cancel: Mutex<Option<watch::Sender<bool>>>,
    login_done: Mutex<Option<oneshot::Receiver<Result<()>>>>,
    engine: tokio::sync::Mutex<Option<Arc<Engine>>>,
    /// Endpoints Spotify answered with a long 429, and until when: asking
    /// again before then only fails again, and may lengthen the wait.
    /// Kept in `api-limits.json`, so a relaunch does not ask again either.
    limited: Mutex<std::collections::HashMap<String, u64>>,
    /// The Web API's answers kept on disk (`api_cache`).
    api_cache: ApiCache,
    /// Paces Web API calls and stops them all for a while after a 429.
    pacer: Pacer,
    /// One call at a time for the same URL.
    coalescer: Coalescer,
}

#[derive(Serialize)]
pub struct Status {
    web_signed_in: bool,
    client_id: Option<String>,
    playback_signed_in: bool,
    engine_connected: bool,
}

impl Core {
    pub fn init(data_dir: PathBuf, cache_dir: PathBuf) -> Result<&'static Core> {
        if let Some(core) = CORE.get() {
            return Ok(core);
        }
        std::fs::create_dir_all(&data_dir)?;
        // Keep storage at its minimum: drop the streaming buffers left by
        // the last run and the audio cache older versions kept.
        for stale in ["tmp", "audio"] {
            let _ = std::fs::remove_dir_all(cache_dir.join(stale));
        }
        std::fs::create_dir_all(cache_dir.join("tmp"))?;
        let rt = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(3)
            .thread_name("spotifast-core")
            .enable_all()
            .build()?;
        let http = reqwest::Client::builder()
            .user_agent(concat!("Spotifast-Android/", env!("CARGO_PKG_VERSION")))
            .timeout(Duration::from_secs(30))
            .build()?;
        let web = StoredToken::load(&data_dir.join("web-token.json"));
        let api_cache = ApiCache::new(cache_dir.join("api"));
        let limited = Mutex::new(load_limits(&data_dir));
        let core = Core {
            rt,
            http,
            data_dir,
            cache_dir,
            web: tokio::sync::Mutex::new(web),
            playback_token: Arc::default(),
            login_cancel: Mutex::new(None),
            login_done: Mutex::new(None),
            engine: tokio::sync::Mutex::new(None),
            limited,
            api_cache,
            pacer: Pacer::default(),
            coalescer: Coalescer::default(),
        };
        let _ = CORE.set(core);
        Ok(CORE.get().expect("core was just set"))
    }

    pub fn get() -> Result<&'static Core> {
        CORE.get().ok_or_else(|| anyhow!("Native.init was not called"))
    }

    pub fn status(&self) -> Status {
        self.rt.block_on(async {
            let web = self.web.lock().await;
            Status {
                web_signed_in: web.is_some(),
                client_id: web.as_ref().map(|token| token.client_id.clone()),
                playback_signed_in: self.playback_token.lock().unwrap().is_some()
                    || Engine::has_credentials(&self.data_dir),
                engine_connected: self
                    .engine
                    .lock()
                    .await
                    .as_ref()
                    .is_some_and(|engine| engine.connected()),
            }
        })
    }

    // ----- Sign-in -----

    /// Starts the Web API sign-in for the listener's own Spotify app and
    /// returns the URL to open in the browser.
    pub fn begin_web_login(&'static self, client_id: &str) -> Result<String> {
        if !auth::looks_like_client_id(client_id) {
            bail!("A Client ID is 32 letters and digits from the Spotify developer dashboard.");
        }
        let grant = Grant::personal_web_api(client_id)?;
        self.begin_login(grant, move |core, grant, response| {
            Box::pin(async move {
                let token = StoredToken::from_response(&grant.client_id, response, None)?;
                core.save_web(&token)?;
                *core.web.lock().await = Some(token);
                Ok(())
            })
        })
    }

    /// Starts the playback sign-in with the identity librespot streams as.
    pub fn begin_playback_login(&'static self) -> Result<String> {
        self.begin_login(Grant::playback(), move |core, _grant, response| {
            Box::pin(async move {
                *core.playback_token.lock().unwrap() = Some(response.access_token);
                Ok(())
            })
        })
    }

    fn begin_login(
        &'static self,
        grant: Grant,
        finish: impl FnOnce(
            &'static Core,
            Grant,
            auth::TokenResponse,
        ) -> std::pin::Pin<Box<dyn std::future::Future<Output = Result<()>> + Send>>
        + Send
        + 'static,
    ) -> Result<String> {
        self.cancel_login();
        let flow = auth::begin(grant.clone());
        // A cancelled sign-in lets go of the port as its task ends.
        let listener = self.rt.block_on(async {
            let mut tries = 0;
            loop {
                match auth::listen_for_redirect(grant.redirect_port) {
                    Ok(listener) => break Ok(listener),
                    Err(error) if tries >= 20 => break Err(error),
                    Err(_) => {
                        tries += 1;
                        tokio::time::sleep(Duration::from_millis(100)).await;
                    }
                }
            }
        })?;
        let (cancel, cancel_rx) = watch::channel(false);
        let (done_tx, done) = oneshot::channel();
        let state = flow.state.clone();
        let verifier = flow.verifier.clone();
        self.rt.spawn(async move {
            let result = async {
                let code = auth::wait_for_code_on_listener(listener, &state, cancel_rx).await?;
                let response = auth::exchange_code(&self.http, &grant, &code, &verifier).await?;
                finish(self, grant, response).await
            }
            .await;
            let _ = done_tx.send(result);
        });
        *self.login_cancel.lock().unwrap() = Some(cancel);
        *self.login_done.lock().unwrap() = Some(done);
        Ok(flow.url)
    }

    /// Waits for the sign-in started last to finish.
    pub fn await_login(&self) -> Result<()> {
        let done = self
            .login_done
            .lock()
            .unwrap()
            .take()
            .ok_or_else(|| anyhow!("no sign-in in progress"))?;
        self.rt
            .block_on(done)
            .map_err(|_| anyhow!("sign-in cancelled"))?
    }

    pub fn cancel_login(&self) {
        if let Some(cancel) = self.login_cancel.lock().unwrap().take() {
            log::info!("cancelling the sign-in");
            let _ = cancel.send(true);
        }
    }

    pub fn sign_out(&self) -> Result<()> {
        self.rt.block_on(async {
            if let Some(engine) = self.engine.lock().await.take() {
                engine.shutdown();
            }
            *self.web.lock().await = None;
        });
        *self.playback_token.lock().unwrap() = None;
        let _ = std::fs::remove_file(self.web_path());
        Engine::forget_credentials(&self.data_dir);
        // The answers kept are the account's; they go with it.
        self.api_cache.clear();
        self.limited.lock().unwrap().clear();
        let _ = std::fs::remove_file(self.data_dir.join(LIMITS_FILE));
        Ok(())
    }

    fn web_path(&self) -> PathBuf {
        self.data_dir.join("web-token.json")
    }

    fn save_web(&self, token: &StoredToken) -> Result<()> {
        write_atomic(&self.web_path(), &serde_json::to_vec(token)?)
    }

    // ----- Web API -----

    async fn access_token(&self, force_refresh: bool) -> Result<String> {
        let mut guard = self.web.lock().await;
        let token = guard
            .as_mut()
            .ok_or_else(|| anyhow!("Sign in to Spotify first."))?;
        if force_refresh || token.needs_refresh() {
            let response = auth::refresh(&self.http, &token.client_id, &token.refresh_token)
                .await
                .map_err(|error| anyhow!("{error}"))?;
            let renewed = StoredToken::from_response(
                &token.client_id,
                response,
                Some(&token.refresh_token),
            )?;
            self.save_web(&renewed)?;
            *token = renewed;
        }
        Ok(token.access_token.clone())
    }

    /// One Web API request. `path` is either a path under `/v1` or a full
    /// URL (the `next` link of a page). Returns the response body, `{}` when
    /// Spotify sends none.
    pub fn api(&self, method: &str, path: &str, body: Option<String>) -> Result<String> {
        // Spotify refuses an artist's popular songs to apps in development
        // mode, so asking the Web API first only spent the Client ID's
        // limit; the playback session has them, and the Web API is the
        // fallback while it is not connected.
        if method == "GET"
            && let Some(id) = path
                .strip_prefix("/artists/")
                .and_then(|rest| rest.strip_suffix("/top-tracks"))
            && let Ok(tracks) = self.session_top_tracks(id)
        {
            return Ok(tracks);
        }
        let answer = self.web_api(method, path, body);
        // An album or an artist the Web API refuses (a 429 with nothing
        // kept) is read through the playback session, which has its own limits.
        if answer.is_err() && method == "GET" {
            let plain = path.split('?').next().unwrap_or("");
            let segments: Vec<&str> = plain.trim_start_matches('/').split('/').collect();
            // A playlist's later pages never come here: the session answers
            // with every song in the first, which says there is no next.
            let first_page = !path.contains("offset=") || path.contains("offset=0");
            let read = match segments.as_slice() {
                ["albums", id] => Some(("album", *id)),
                ["artists", id] => Some(("artist", *id)),
                ["playlists", id, "items"] if first_page => Some(("playlist", *id)),
                _ => None,
            };
            if let Some((kind, id)) = read
                && let Ok(found) = self.session_metadata(kind, id)
            {
                // Kept like a Web API answer, so the next look is instant
                // and the session is not asked again for a while.
                let url = format!("{API_BASE}{path}");
                self.api_cache.put(plain, &url, &found);
                return Ok(found);
            }
        }
        answer
    }

    fn session_metadata(&self, kind: &str, id: &str) -> Result<String> {
        self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            let engine = engine.ok_or_else(|| anyhow!("Playback is not connected."))?;
            match kind {
                "album" => engine.album(id).await,
                "playlist" => engine.playlist_items(id).await,
                _ => engine.artist(id).await,
            }
        })
    }

    /// The whole playlist library over the playback session; see
    /// [`Engine::library`].
    pub fn library(&self) -> Result<String> {
        self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            let engine = engine.ok_or_else(|| anyhow!("Playback is not connected."))?;
            engine.library().await
        })
    }

    /// A read over the playback session: `lyrics`, `radio`, `credits` or `cover` of `uri`.
    pub fn session_read(&self, what: &str, uri: &str) -> Result<String> {
        if what == "releases" {
            return self.session_releases(uri);
        }
        self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            let engine = engine.ok_or_else(|| anyhow!("Playback is not connected."))?;
            match what {
                "lyrics" => engine.lyrics(uri).await,
                "radio" => engine.radio(uri).await,
                "credits" => engine.credits(uri).await,
                "cover" => engine.playlist_cover(uri).await,
                _ => Err(anyhow!("unknown session read {what}")),
            }
        })
    }

    /// An artist's releases for `path`, the first page's Web API path
    /// (`/artists/{id}/albums?include_groups=…`), read through the playback
    /// session in one answer that holds them all. Kept under that path like
    /// a Web API answer, so it is the same day's answer whichever gave it.
    fn session_releases(&self, path: &str) -> Result<String> {
        let (plain, query) = path.split_once('?').unwrap_or((path, ""));
        let id = plain
            .strip_prefix("/artists/")
            .and_then(|rest| rest.strip_suffix("/albums"))
            .ok_or_else(|| anyhow!("not an artist's releases: {path}"))?;
        let groups: Vec<&str> = query
            .split('&')
            .find_map(|pair| pair.strip_prefix("include_groups="))
            .map(|list| list.split(',').collect())
            .unwrap_or_else(|| vec!["album", "single", "compilation", "appears_on"]);
        let url = format!("{API_BASE}{path}");
        if let Some(lifetime) = api_cache::lifetime(plain)
            && let Some((text, age)) = self.api_cache.get(plain, &url)
            && age < lifetime
        {
            return Ok(text);
        }
        let found = self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            let engine = engine.ok_or_else(|| anyhow!("Playback is not connected."))?;
            engine.artist_releases(id, &groups, MAX_SESSION_RELEASES).await
        })?;
        self.api_cache.put(plain, &url, &found);
        Ok(found)
    }

    fn session_top_tracks(&self, id: &str) -> Result<String> {
        self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            let engine = engine.ok_or_else(|| anyhow!("Playback is not connected."))?;
            engine.artist_top_tracks(id).await
        })
    }

    /// A Web API call through the answers kept on disk (`api_cache`): a
    /// recent one is used without asking, an old one when Spotify cannot
    /// answer, and a change drops what it makes stale.
    fn web_api(&self, method: &str, path: &str, body: Option<String>) -> Result<String> {
        let url = if path.starts_with("https://") {
            path.to_string()
        } else {
            format!("{API_BASE}{path}")
        };
        let endpoint = url.trim_start_matches(API_BASE).split('?').next().unwrap_or("").to_string();
        let kept = if method == "GET" { api_cache::lifetime(&endpoint) } else { None };
        if let Some(lifetime) = kept
            && let Some((text, age)) = self.api_cache.get(&endpoint, &url)
            && age < lifetime
        {
            return Ok(text);
        }
        // While Spotify is refusing, an old answer beats waiting for the brake.
        if kept.is_some()
            && self.pacer.braked()
            && let Some((text, _)) = self.api_cache.get(&endpoint, &url)
        {
            return Ok(text);
        }
        let outcome = if method == "GET" {
            // Two screens asking for the same thing at once ask Spotify once.
            self.coalescer.run(&url, || self.web_api_network(method, path, body))
        } else {
            self.web_api_network(method, path, body)
        };
        match outcome {
            Ok(text) => {
                if kept.is_some() {
                    self.api_cache.put(&endpoint, &url, &text);
                } else if method != "GET" {
                    self.api_cache.forget(&api_cache::touched(&endpoint));
                }
                Ok(text)
            }
            Err(error) => match kept.and_then(|_| self.api_cache.get(&endpoint, &url)) {
                Some((text, _)) => {
                    log::info!("Web API GET {endpoint}: using the kept answer ({error:#})");
                    Ok(text)
                }
                None => Err(error),
            },
        }
    }

    /// Drops the kept answers of the scopes of [`paths`], for a refresh the user asked for.
    pub fn forget(&self, paths: &[&str]) {
        let scopes: Vec<String> = paths.iter().map(|path| api_cache::scope(path.split('?').next().unwrap_or(""))).collect();
        // The limits stay: a Retry-After is Spotify's, and asking again
        // before it ends only gets another 429 (and may make it longer).
        self.api_cache.forget(&scopes);
    }

    fn save_limits(&self) {
        let now = unix_now();
        let mut limited = self.limited.lock().unwrap();
        limited.retain(|_, until| *until > now);
        if let Ok(bytes) = serde_json::to_vec(&*limited) {
            let _ = write_atomic(&self.data_dir.join(LIMITS_FILE), &bytes);
        }
    }

    fn web_api_network(&self, method: &str, path: &str, body: Option<String>) -> Result<String> {
        let url = if path.starts_with("https://") {
            path.to_string()
        } else {
            format!("{API_BASE}{path}")
        };
        let method = reqwest::Method::from_bytes(method.as_bytes())?;
        // The path without its query, so the log names the endpoint only.
        let endpoint = url.trim_start_matches(API_BASE).split('?').next().unwrap_or("").to_string();
        // Spotify refuses a kind of call (every playlist's songs, say), not
        // one URL: the limit is kept for the endpoint with its ids left out.
        let key = format!("{method} {}", endpoint_pattern(&endpoint));
        {
            let limited = self.limited.lock().unwrap();
            // "(until …)" carries the Unix time it ends, for the app to say when.
            if let Some(until) = limited.get(&key).filter(|until| **until > unix_now()) {
                bail!("Spotify: Too many requests (until {until})");
            }
        }
        self.rt.block_on(async {
            let mut refreshed = false;
            let mut attempt = 0;
            loop {
                attempt += 1;
                self.pacer.wait().await;
                // One line per call that reaches Spotify, to count them.
                log::info!("Web API {method} {}", url.trim_start_matches(API_BASE));
                let token = self.access_token(false).await?;
                let mut request = self
                    .http
                    .request(method.clone(), &url)
                    .bearer_auth(&token);
                if let Some(body) = &body {
                    // A playlist cover goes as base64 JPEG; everything else is JSON.
                    let content_type = if url.ends_with("/images") {
                        "image/jpeg"
                    } else {
                        "application/json"
                    };
                    request = request
                        .header(reqwest::header::CONTENT_TYPE, content_type)
                        .body(body.clone());
                } else if method != reqwest::Method::GET {
                    request = request.header(reqwest::header::CONTENT_LENGTH, "0");
                }
                let response = request.send().await.context("Spotify could not be reached")?;
                let status = response.status();
                if status == reqwest::StatusCode::UNAUTHORIZED && !refreshed {
                    refreshed = true;
                    self.access_token(true).await?;
                    continue;
                }
                if status == reqwest::StatusCode::TOO_MANY_REQUESTS {
                    let asked = response
                        .headers()
                        .get(reqwest::header::RETRY_AFTER)
                        .and_then(|value| value.to_str().ok())
                        .and_then(|value| value.parse::<u64>().ok());
                    log::warn!("Web API {key}: 429, retry after {asked:?} s");
                    // Spotify's limit is the Client ID's, not the endpoint's: every call waits.
                    self.pacer.brake(Duration::from_secs(asked.unwrap_or(2)));
                    // A long wait is Spotify's limit for a while, not a burst:
                    // waiting it out would freeze the caller, so give up now.
                    // A short wait is a burst: the brake holds the next try until it passes.
                    if attempt < 3 && asked.unwrap_or(2) <= 10 {
                        continue;
                    }
                    if let Some(wait) = asked.filter(|wait| *wait > 10) {
                        let until = unix_now() + wait;
                        self.limited.lock().unwrap().insert(key.clone(), until);
                        self.save_limits();
                        bail!("Spotify: Too many requests (until {until})");
                    }
                }
                let text = response.text().await.unwrap_or_default();
                if !status.is_success() {
                    let message = serde_json::from_str::<serde_json::Value>(&text)
                        .ok()
                        .and_then(|value| value["error"]["message"].as_str().map(str::to_string))
                        .unwrap_or_else(|| status.to_string());
                    bail!("Spotify: {message}");
                }
                return Ok(if text.trim().is_empty() {
                    "{}".to_string()
                } else {
                    text
                });
            }
        })
    }

    // ----- Playback -----

    /// Connects this phone to Spotify Connect, signing librespot in with
    /// the playback grant or the credentials it kept from last time.
    pub fn connect(&self, device_name: &str) -> Result<()> {
        let token = self.playback_token.lock().unwrap().clone();
        let grant = match token {
            Some(token) => {
                let me: serde_json::Value = serde_json::from_str(&self.api("GET", "/me", None)?)?;
                let username = me["id"]
                    .as_str()
                    .filter(|id| !id.is_empty())
                    .ok_or_else(|| anyhow!("Spotify did not say which account is signed in."))?
                    .to_string();
                Some((username, token))
            }
            None => None,
        };
        self.rt.block_on(async {
            let mut engine = self.engine.lock().await;
            if engine.as_ref().is_some_and(|engine| engine.connected()) {
                return Ok(());
            }
            if let Some(old) = engine.take() {
                old.shutdown();
            }
            let connected =
                Engine::connect(&self.data_dir, &self.cache_dir, device_name, grant).await;
            // Used or refused, the one-time token is spent: a refusal brings
            // back "Set up playback here" instead of failing every song.
            *self.playback_token.lock().unwrap() = None;
            let connected = connected?;
            *engine = Some(Arc::new(connected));
            Ok(())
        })
    }

    pub fn command(&self, json: &str) -> Result<()> {
        let command: Command = serde_json::from_str(json).context("unknown player command")?;
        self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            let engine = engine.ok_or_else(|| anyhow!("Playback is not connected."))?;
            engine.command(command)
        })
    }

    pub fn player_state(&self) -> Result<String> {
        self.rt.block_on(async {
            let engine = self.engine.lock().await.clone();
            Ok(match engine {
                Some(engine) => serde_json::to_string(&engine.state())?,
                None => "{\"connected\":false}".to_string(),
            })
        })
    }

    pub fn disconnect(&self) {
        self.rt.block_on(async {
            if let Some(engine) = self.engine.lock().await.take() {
                engine.shutdown();
            }
        });
    }
}

const LIMITS_FILE: &str = "api-limits.json";

/// The most releases one artist's tab reads through the session, as the
/// app reads at most through the Web API.
const MAX_SESSION_RELEASES: usize = 300;

/// An endpoint with its Spotify ids (22 letters and digits) as `{id}`:
/// `/playlists/0h08oOyjeHO7vyWSxXepk5/items` is `/playlists/{id}/items`.
fn endpoint_pattern(endpoint: &str) -> String {
    endpoint
        .split('/')
        .map(|part| if part.len() == 22 && part.chars().all(|c| c.is_ascii_alphanumeric()) { "{id}" } else { part })
        .collect::<Vec<_>>()
        .join("/")
}

fn unix_now() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

/// The endpoints still under a long 429, by `METHOD /path`, until when (Unix seconds).
fn load_limits(data_dir: &Path) -> std::collections::HashMap<String, u64> {
    let now = unix_now();
    std::fs::read(data_dir.join(LIMITS_FILE))
        .ok()
        .and_then(|bytes| serde_json::from_slice::<std::collections::HashMap<String, u64>>(&bytes).ok())
        .unwrap_or_default()
        .into_iter()
        .filter(|(_, until)| *until > now)
        // Limits kept by an older version name one id each.
        .map(|(key, until)| match key.split_once(' ') {
            Some((method, endpoint)) => (format!("{method} {}", endpoint_pattern(endpoint)), until),
            None => (key, until),
        })
        .fold(std::collections::HashMap::new(), |mut limits, (key, until)| {
            let kept: &mut u64 = limits.entry(key).or_insert(0);
            *kept = (*kept).max(until);
            limits
        })
}

pub(crate) fn write_atomic(path: &Path, contents: &[u8]) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let temporary = path.with_extension("tmp");
    std::fs::write(&temporary, contents)?;
    std::fs::rename(&temporary, path)?;
    Ok(())
}

#[cfg(test)]
mod pattern_tests {
    #[test]
    fn a_limit_covers_every_id() {
        assert_eq!(super::endpoint_pattern("/playlists/0h08oOyjeHO7vyWSxXepk5/items"), "/playlists/{id}/items");
        assert_eq!(super::endpoint_pattern("/me/playlists"), "/me/playlists");
        assert_eq!(super::endpoint_pattern("/search"), "/search");
    }
}
