//! The Web API's answers kept on disk, so most screens open without asking
//! Spotify and a refusal (a 429, or no network) shows the last answer
//! instead of an error.
//!
//! Each GET answer is a file named by its endpoint's scope (the first two
//! path segments, such as `/playlists/<id>` or `/me/tracks`) and its full
//! URL, dated by its modification time. An answer younger than its
//! endpoint's lifetime is used without asking; an older one only when
//! Spotify cannot answer. A change the app makes drops the scopes it
//! touches. The whole cache stays under [`MAX_BYTES`], so the installed app
//! with its data stays under 50 MB; the oldest answers go first.

use std::collections::hash_map::DefaultHasher;
use std::hash::{Hash, Hasher};
use std::path::PathBuf;
use std::time::{Duration, SystemTime};

/// About 20 MB is the installed app and its own data; this keeps the total
/// under 50 MB with room to spare.
pub const MAX_BYTES: u64 = 25 * 1024 * 1024;

/// Marks a cache written by this version; see [`ApiCache::new`].
const FORMAT_MARKER: &str = "format-2";

const MINUTE: u64 = 60;
const HOUR: u64 = 60 * MINUTE;
const DAY: u64 = 24 * HOUR;

pub struct ApiCache {
    dir: PathBuf,
}

/// The first two segments of an API path: what one change can touch.
pub fn scope(endpoint: &str) -> String {
    let mut parts = endpoint.trim_start_matches('/').split('/');
    match (parts.next(), parts.next()) {
        (Some(a), Some(b)) => format!("/{a}/{b}"),
        (Some(a), None) => format!("/{a}"),
        _ => "/".into(),
    }
}

/// How long an answer from [`endpoint`] is used without asking again;
/// None for what is live (the player) and is never kept.
pub fn lifetime(endpoint: &str) -> Option<Duration> {
    let secs = if endpoint == "/me/player/recently-played" {
        MINUTE
    } else if endpoint.starts_with("/me/player") {
        return None;
    } else if endpoint == "/me/tracks" || (endpoint.starts_with("/playlists/") && endpoint.ends_with("/items")) {
        // The app keeps these songs itself, compact and by playlist version
        // (SongStore): the raw pages were 18 MB for one playlist of 7870.
        return None;
    } else if endpoint == "/me" {
        DAY
    } else if endpoint.starts_with("/me/top/") {
        6 * HOUR
    } else if endpoint.starts_with("/artists/") || endpoint.starts_with("/albums/") || endpoint.starts_with("/shows/") {
        // Releases and pictures change rarely; new releases come through the bells.
        DAY
    } else if endpoint.starts_with("/search") {
        HOUR
    } else {
        // The library and playlists: the app's own changes drop them at once,
        // so this only bounds how late a change made elsewhere shows.
        15 * MINUTE
    };
    Some(Duration::from_secs(secs))
}

/// The scopes a successful change to [`endpoint`] makes stale.
pub fn touched(endpoint: &str) -> Vec<String> {
    let own = scope(endpoint);
    if own == "/me/player" {
        return Vec::new();
    }
    let mut scopes = vec![own.clone()];
    if own == "/me/library" {
        // One endpoint saves and removes songs, albums, shows, artists and playlists.
        for other in ["/me/tracks", "/me/albums", "/me/shows", "/me/following", "/me/playlists"] {
            scopes.push(other.into());
        }
    } else if own.starts_with("/playlists/") {
        // A playlist's name, cover and size show in the library's list.
        scopes.push("/me/playlists".into());
    }
    scopes
}

fn hash(text: &str) -> u64 {
    let mut hasher = DefaultHasher::new();
    text.hash(&mut hasher);
    hasher.finish()
}

impl ApiCache {
    pub fn new(dir: PathBuf) -> Self {
        // Answers kept by an older version may include songs pages, no
        // longer kept here (the app keeps those itself): start again once.
        let marker = dir.join(FORMAT_MARKER);
        if dir.exists() && !marker.exists() {
            let _ = std::fs::remove_dir_all(&dir);
        }
        if std::fs::create_dir_all(&dir).is_ok() {
            let _ = std::fs::write(&marker, b"");
        }
        Self { dir }
    }

    fn file(&self, endpoint: &str, url: &str) -> PathBuf {
        self.dir.join(format!("{:016x}-{:016x}.json", hash(&scope(endpoint)), hash(url)))
    }

    /// The kept answer for [`url`] and how old it is.
    pub fn get(&self, endpoint: &str, url: &str) -> Option<(String, Duration)> {
        let path = self.file(endpoint, url);
        let age = std::fs::metadata(&path)
            .and_then(|meta| meta.modified())
            .ok()
            .and_then(|modified| SystemTime::now().duration_since(modified).ok())
            .unwrap_or(Duration::MAX);
        std::fs::read_to_string(path).ok().map(|text| (text, age))
    }

    pub fn put(&self, endpoint: &str, url: &str, text: &str) {
        if text.len() as u64 > MAX_BYTES / 10 {
            return;
        }
        let path = self.file(endpoint, url);
        let _ = std::fs::create_dir_all(&self.dir);
        // Written aside and renamed, so a reader never sees half an answer;
        // the name is unique, so two threads keeping one URL do not collide.
        let nanos = SystemTime::now().duration_since(SystemTime::UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or(0);
        let temporary = path.with_extension(format!("{nanos}.tmp"));
        if std::fs::write(&temporary, text).is_ok() && std::fs::rename(&temporary, &path).is_err() {
            let _ = std::fs::remove_file(&temporary);
        }
        self.trim();
    }

    /// Makes every answer in [`scopes`] stale: the next look asks Spotify,
    /// but the old answer is still there to show if Spotify cannot answer.
    pub fn forget(&self, scopes: &[String]) {
        let prefixes: Vec<String> = scopes.iter().map(|s| format!("{:016x}-", hash(s))).collect();
        for entry in std::fs::read_dir(&self.dir).into_iter().flatten().flatten() {
            let name = entry.file_name();
            let name = name.to_string_lossy();
            if prefixes.iter().any(|prefix| name.starts_with(prefix.as_str())) {
                let stale = std::fs::OpenOptions::new()
                    .write(true)
                    .open(entry.path())
                    .and_then(|file| file.set_modified(SystemTime::UNIX_EPOCH));
                if stale.is_err() {
                    let _ = std::fs::remove_file(entry.path());
                }
            }
        }
    }

    pub fn clear(&self) {
        let _ = std::fs::remove_dir_all(&self.dir);
    }

    /// Keeps the cache under [`MAX_BYTES`], dropping the oldest answers.
    fn trim(&self) {
        let mut files: Vec<(SystemTime, u64, PathBuf)> = std::fs::read_dir(&self.dir)
            .into_iter()
            .flatten()
            .flatten()
            .filter(|entry| entry.file_name() != FORMAT_MARKER)
            .filter_map(|entry| {
                let meta = entry.metadata().ok()?;
                Some((meta.modified().ok()?, meta.len(), entry.path()))
            })
            .collect();
        let mut total: u64 = files.iter().map(|(_, len, _)| len).sum();
        if total <= MAX_BYTES {
            return;
        }
        // Logged, so a 429 that keeps coming can be told apart from a cache too small.
        log::info!("API cache full ({} KB of {} KB): dropping the oldest answers", total / 1024, MAX_BYTES / 1024);
        files.sort_by_key(|(modified, _, _)| *modified);
        for (_, len, path) in files {
            if total <= MAX_BYTES * 9 / 10 {
                break;
            }
            if std::fs::remove_file(path).is_ok() {
                total -= len;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scopes_follow_the_first_two_segments() {
        assert_eq!(scope("/playlists/abc/items"), "/playlists/abc");
        assert_eq!(scope("/me/tracks"), "/me/tracks");
        assert_eq!(scope("/me"), "/me");
    }

    #[test]
    fn the_player_is_never_kept_and_its_history_briefly() {
        assert_eq!(lifetime("/me/player/devices"), None);
        assert_eq!(lifetime("/me/player/recently-played"), Some(Duration::from_secs(60)));
        assert!(lifetime("/artists/x").unwrap() > lifetime("/me/playlists").unwrap());
    }

    #[test]
    fn a_change_drops_what_it_shows_in() {
        assert!(touched("/me/library").contains(&"/me/albums".to_string()));
        assert_eq!(touched("/playlists/p/items"), vec!["/playlists/p".to_string(), "/me/playlists".to_string()]);
        assert!(touched("/me/player/play").is_empty());
    }

    #[test]
    fn keeps_forgets_and_stays_small() {
        let dir = std::env::temp_dir().join(format!("spotifast-api-cache-{}", std::process::id()));
        let cache = ApiCache::new(dir.clone());
        cache.put("/me/tracks", "u1", "{\"a\":1}");
        cache.put("/playlists/p", "u2", "{\"b\":2}");
        assert_eq!(cache.get("/me/tracks", "u1").unwrap().0, "{\"a\":1}");
        cache.forget(&touched("/me/library"));
        // Forgotten is stale, not gone: still there for when Spotify cannot answer.
        let (text, age) = cache.get("/me/tracks", "u1").unwrap();
        assert_eq!(text, "{\"a\":1}");
        assert!(age > Duration::from_secs(365 * 24 * 3600));
        assert!(cache.get("/playlists/p", "u2").unwrap().1 < Duration::from_secs(60));
        cache.clear();
        assert!(cache.get("/playlists/p", "u2").is_none());
        let _ = std::fs::remove_dir_all(dir);
    }
}
