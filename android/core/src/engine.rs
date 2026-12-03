//! Local playback: one librespot session, player and Spirc, which makes this
//! phone a Spotify Connect device other clients can see and control.

use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use anyhow::{Context, Result, anyhow};
use librespot_connect::{
    ConnectConfig, LoadContextOptions, LoadRequest, LoadRequestOptions, Options, PlayingTrack,
    Spirc,
};
use librespot_core::{
    SpotifyUri,
    authentication::Credentials,
    cache::Cache,
    config::{DeviceType, SessionConfig},
    session::Session,
};
use librespot_protocol::authentication::AuthenticationType;
use librespot_metadata::audio::{AudioItem, UniqueFields};
use librespot_playback::{
    audio_backend,
    config::{AudioFormat, Bitrate, PlayerConfig, VolumeCtrl},
    mixer::{self, Mixer, MixerConfig},
    player::{Player, PlayerEvent},
};
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, Default, Serialize)]
pub struct Track {
    uri: String,
    title: String,
    artists: Vec<String>,
    /// The artists' URIs, in the order of `artists`; empty for a local file.
    artist_uris: Vec<String>,
    album: String,
    art_url: Option<String>,
    duration_ms: u32,
    explicit: bool,
}

/// What the interface and the media session show. `position_at` is the
/// Unix time in milliseconds when `position_ms` was true; while playing,
/// the position now is `position_ms + (now - position_at)`.
#[derive(Clone, Debug, Default, Serialize)]
pub struct State {
    connected: bool,
    playing: bool,
    loading: bool,
    position_ms: u32,
    position_at: u64,
    track: Option<Track>,
    volume: u16,
    shuffle: bool,
    repeat: &'static str,
    /// The Connect client that last told this device what to play.
    active_client: String,
    error: Option<String>,
    /// The queue ran out (or nothing was loaded): play has nothing to resume.
    #[serde(skip)]
    stopped: bool,
    /// What this phone last loaded, to start over from when stopped.
    #[serde(skip)]
    last_load: Option<(Option<String>, Vec<String>)>,
}

#[derive(Deserialize)]
#[serde(tag = "cmd", rename_all = "snake_case")]
pub enum Command {
    /// Play a context (playlist, album, artist) or a list of tracks,
    /// starting at `offset` (a track URI) or `index`.
    Load {
        context: Option<String>,
        #[serde(default)]
        uris: Vec<String>,
        offset: Option<String>,
        index: Option<u32>,
        #[serde(default)]
        shuffle: bool,
        /// Where to start the first song, to load a changed list without
        /// starting the song playing now over.
        #[serde(default)]
        position_ms: u32,
    },
    Toggle,
    Play,
    Pause,
    Next,
    Prev,
    Seek {
        ms: u32,
    },
    Volume {
        value: u16,
    },
    Shuffle {
        on: bool,
    },
    Repeat {
        mode: String,
    },
    Queue {
        uri: String,
    },
    /// Take over whatever is playing on another device.
    Transfer,
}

pub struct Engine {
    spirc: Spirc,
    session: Session,
    state: Arc<Mutex<State>>,
    alive: Arc<AtomicBool>,
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

fn librespot_dir(data_dir: &Path) -> std::path::PathBuf {
    data_dir.join("librespot")
}

fn device_id(data_dir: &Path) -> String {
    let path = data_dir.join("device-id");
    if let Ok(id) = std::fs::read_to_string(&path)
        && id.trim().len() == 40
    {
        return id.trim().to_string();
    }
    let mut bytes = [0u8; 20];
    rand::RngCore::fill_bytes(&mut rand::rng(), &mut bytes);
    let id: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    let _ = crate::core::write_atomic(&path, id.as_bytes());
    id
}

impl Engine {
    pub fn has_credentials(data_dir: &Path) -> bool {
        librespot_dir(data_dir).join("credentials.json").exists()
    }

    pub fn forget_credentials(data_dir: &Path) {
        let _ = std::fs::remove_file(librespot_dir(data_dir).join("credentials.json"));
    }

    pub async fn connect(
        data_dir: &Path,
        cache_dir: &Path,
        device_name: &str,
        // The playback grant's token, with the account it belongs to.
        access_token: Option<(String, String)>,
    ) -> Result<Self> {
        // No audio cache: every song streams, so storage never grows. Only
        // the credentials and the volume are kept, a few hundred bytes.
        let cache = Cache::new(
            Some(librespot_dir(data_dir)),
            Some(librespot_dir(data_dir)),
            None,
            None,
        )
        .context("unable to open the playback cache")?;
        let credentials = match access_token {
            // Spotify refuses a token login without the account name, as
            // the desktop's `playback_credentials` does it.
            Some((username, token)) => Credentials {
                username: Some(username),
                auth_type: AuthenticationType::AUTHENTICATION_SPOTIFY_TOKEN,
                auth_data: token.into_bytes(),
            },
            None => cache
                .credentials()
                .ok_or_else(|| anyhow!("Set up playback on this phone first."))?,
        };

        let session = Session::new(
            SessionConfig {
                device_id: device_id(data_dir),
                // Streaming buffers; emptied each time the app starts.
                tmp_dir: cache_dir.join("tmp"),
                ..SessionConfig::default()
            },
            Some(cache),
        );

        let mixer_builder =
            mixer::find(Some("softvol")).ok_or_else(|| anyhow!("soft volume mixer missing"))?;
        let mixer: Arc<dyn Mixer> = mixer_builder(MixerConfig {
            volume_ctrl: VolumeCtrl::Cubic(VolumeCtrl::DEFAULT_DB_RANGE),
            ..MixerConfig::default()
        })
        .context("unable to create the mixer")?;

        let backend = audio_backend::find(Some("rodio".to_string()))
            .ok_or_else(|| anyhow!("audio output missing"))?;
        let player = Player::new(
            PlayerConfig {
                bitrate: Bitrate::Bitrate160,
                position_update_interval: Some(Duration::from_secs(1)),
                ..PlayerConfig::default()
            },
            session.clone(),
            mixer.get_soft_volume(),
            move || backend(None, AudioFormat::default()),
        );

        let state = Arc::new(Mutex::new(State {
            repeat: "off",
            volume: u16::MAX,
            ..State::default()
        }));
        tokio::spawn(run_events(
            player.get_player_event_channel(),
            Arc::clone(&state),
        ));

        let (spirc, task) = Spirc::new(
            ConnectConfig {
                name: device_name.to_string(),
                device_type: DeviceType::Smartphone,
                initial_volume: u16::MAX,
                ..ConnectConfig::default()
            },
            session.clone(),
            credentials,
            Arc::clone(&player),
            mixer,
        )
        .await
        .context("unable to connect to Spotify")?;

        let alive = Arc::new(AtomicBool::new(true));
        {
            let alive = Arc::clone(&alive);
            let state = Arc::clone(&state);
            tokio::spawn(async move {
                task.await;
                alive.store(false, Ordering::SeqCst);
                let mut state = state.lock().unwrap();
                state.connected = false;
                state.playing = false;
            });
        }
        state.lock().unwrap().connected = true;

        Ok(Self {
            spirc,
            session,
            state,
            alive,
        })
    }

    pub fn connected(&self) -> bool {
        self.alive.load(Ordering::SeqCst) && !self.session.is_invalid()
    }

    pub fn state(&self) -> State {
        let mut state = self.state.lock().unwrap().clone();
        state.connected = self.connected();
        state
    }

    /**
     * An artist's popular songs read through the playback session, shaped
     * like the Web API's `top-tracks` answer. Spotify refuses that endpoint
     * to apps in development mode; the session still has the ranking.
     */
    pub async fn artist_top_tracks(&self, id: &str) -> Result<String> {
        use librespot_core::spotify_id::SpotifyId;
        use librespot_metadata::{Artist, Metadata, Track as MetadataTrack};
        let uri = SpotifyUri::Artist { id: SpotifyId::from_base62(id)? };
        let artist = Artist::get(&self.session, &uri).await?;
        let country = self.session.country();
        let ranking = artist
            .top_tracks
            .iter()
            .find(|top| top.country == country)
            .or_else(|| artist.top_tracks.iter().find(|top| top.country == "ZZ"))
            .ok_or_else(|| anyhow!("Spotify has no popular songs for this artist here."))?;
        let mut tracks = Vec::new();
        for uri in ranking.tracks.iter().take(10) {
            let Ok(track) = MetadataTrack::get(&self.session, uri).await else {
                continue;
            };
            let images: Vec<_> = track
                .album
                .covers
                .iter()
                .map(|cover| {
                    serde_json::json!({
                        "url": format!("https://i.scdn.co/image/{}", cover.id.to_base16()),
                        "width": cover.width,
                    })
                })
                .collect();
            let artists: Vec<_> = track
                .artists
                .iter()
                .map(|artist| serde_json::json!({ "name": artist.name }))
                .collect();
            tracks.push(serde_json::json!({
                "uri": uri.to_uri(),
                "name": track.name,
                "duration_ms": track.duration,
                "explicit": track.is_explicit,
                "artists": artists,
                "album": { "name": track.album.name, "images": images },
            }));
        }
        Ok(serde_json::json!({ "tracks": tracks }).to_string())
    }

    /// An album read through the playback session, shaped like the Web
    /// API's `/albums/{id}` answer with every song in one page: what the
    /// album page shows when the Web API refuses (a 429).
    pub async fn album(&self, id: &str) -> Result<String> {
        use librespot_core::spotify_id::SpotifyId;
        use librespot_metadata::{Album, Metadata, Track as MetadataTrack};
        let uri = SpotifyUri::Album { id: SpotifyId::from_base62(id)? };
        let album = Album::get(&self.session, &uri).await?;
        let artists = |list: &librespot_metadata::artist::Artists| -> Vec<serde_json::Value> {
            list.iter()
                .map(|artist| serde_json::json!({ "name": artist.name, "uri": artist.id.to_uri() }))
                .collect()
        };
        let mut items = Vec::new();
        for (number, track_uri) in album.tracks().enumerate() {
            let Ok(track) = MetadataTrack::get(&self.session, track_uri).await else {
                continue;
            };
            items.push(serde_json::json!({
                "uri": track_uri.to_uri(),
                "name": track.name,
                "duration_ms": track.duration,
                "explicit": track.is_explicit,
                "track_number": number + 1,
                "artists": artists(&track.artists),
            }));
        }
        let date = &album.date;
        Ok(serde_json::json!({
            "id": id,
            "uri": uri.to_uri(),
            "name": album.name,
            "release_date": format!("{:04}-{:02}-{:02}", date.year(), u8::from(date.month()), date.day()),
            "images": images(&album.covers),
            "artists": artists(&album.artists),
            "total_tracks": items.len(),
            "tracks": { "items": items, "next": null },
        })
        .to_string())
    }

    /// A playlist's songs read through the playback session, shaped like
    /// the Web API's `/playlists/{id}/items` with every song in one page:
    /// what a playlist shows while the Web API refuses it (a 429 that can
    /// last hours). Songs are read 16 at a time; episodes are left out.
    pub async fn playlist_items(&self, id: &str) -> Result<String> {
        use librespot_core::spotify_id::SpotifyId;
        use librespot_metadata::{Metadata, Playlist, Track as MetadataTrack};
        let uri = SpotifyUri::Playlist { user: None, id: SpotifyId::from_base62(id)? };
        let playlist = Playlist::get(&self.session, &uri).await?;
        let entries: Vec<(SpotifyUri, String)> = playlist
            .contents
            .items
            .iter()
            .map(|item| (item.id.clone(), iso_time(&item.attributes.timestamp)))
            .collect();
        let mut items: Vec<Option<serde_json::Value>> = vec![None; entries.len()];
        for (chunk_index, chunk) in entries.chunks(16).enumerate() {
            let mut reads = tokio::task::JoinSet::new();
            for (offset, (track_uri, _)) in chunk.iter().enumerate() {
                if !matches!(track_uri, SpotifyUri::Track { .. }) {
                    continue;
                }
                let session = self.session.clone();
                let track_uri = track_uri.clone();
                let index = chunk_index * 16 + offset;
                reads.spawn(async move { (index, MetadataTrack::get(&session, &track_uri).await.ok()) });
            }
            while let Some(Ok((index, track))) = reads.join_next().await {
                let Some(track) = track else { continue };
                let (track_uri, added_at) = &entries[index];
                let artists: Vec<_> = track
                    .artists
                    .iter()
                    .map(|artist| serde_json::json!({ "name": artist.name, "uri": artist.id.to_uri() }))
                    .collect();
                let date = &track.album.date;
                items[index] = Some(serde_json::json!({
                    "added_at": added_at,
                    "item": {
                        "uri": track_uri.to_uri(),
                        "name": track.name,
                        "duration_ms": track.duration,
                        "explicit": track.is_explicit,
                        "artists": artists,
                        "album": {
                            "name": track.album.name,
                            "uri": track.album.id.to_uri(),
                            "images": images(&track.album.covers),
                            "release_date": format!("{:04}-{:02}-{:02}", date.year(), u8::from(date.month()), date.day()),
                        },
                    },
                }));
            }
        }
        let items: Vec<_> = items.into_iter().flatten().collect();
        Ok(serde_json::json!({ "items": items, "total": items.len(), "limit": items.len().max(1), "next": null })
            .to_string())
    }

    /// The cover Spotify shows for playlist `uri`, as `{"url": …}` (null
    /// when it has no songs with covers): its own picture, or else the
    /// mosaic of its first four albums Spotify draws, or one album's cover
    /// when it has fewer. For playlists listed without pictures, as the
    /// session's library list is.
    pub async fn playlist_cover(&self, uri: &str) -> Result<String> {
        use librespot_metadata::{Metadata, Playlist, Track as MetadataTrack};
        let playlist = Playlist::get(&self.session, &SpotifyUri::from_uri(uri)?).await?;
        let attributes = &playlist.attributes;
        let own = attributes
            .picture_sizes
            .iter()
            .find(|size| size.target_name == "large")
            .or_else(|| attributes.picture_sizes.first())
            .map(|size| size.url.clone())
            .filter(|url| !url.is_empty())
            .or_else(|| {
                (!attributes.picture.is_empty()).then(|| {
                    let hex: String = attributes.picture.iter().map(|byte| format!("{byte:02x}")).collect();
                    format!("https://i.scdn.co/image/{hex}")
                })
            });
        if let Some(url) = own {
            return Ok(serde_json::json!({ "url": url }).to_string());
        }
        let mut covers: Vec<String> = Vec::new();
        let tracks = playlist.contents.items.iter().filter(|item| matches!(item.id, SpotifyUri::Track { .. }));
        // A few songs past the fourth album, for playlists that start with
        // several songs of one record; never a long walk.
        for item in tracks.take(24) {
            let Ok(track) = MetadataTrack::get(&self.session, &item.id).await else { continue };
            let Some(cover) = track.album.covers.iter().max_by_key(|image| image.width) else { continue };
            let id = cover.id.to_base16();
            if !covers.contains(&id) {
                covers.push(id);
            }
            if covers.len() == 4 {
                break;
            }
        }
        let url = match covers.len() {
            0 => None,
            4 => Some(format!("https://mosaic.scdn.co/640/{}", covers.concat())),
            _ => Some(format!("https://i.scdn.co/image/{}", covers[0])),
        };
        Ok(serde_json::json!({ "url": url }).to_string())
    }

    /// An artist's name and pictures through the playback session, shaped
    /// like the Web API's `/artists/{id}`. The session has no genres, so the
    /// answer leaves them out rather than say there are none.
    pub async fn artist(&self, id: &str) -> Result<String> {
        use librespot_core::spotify_id::SpotifyId;
        use librespot_metadata::{Artist, Metadata};
        let uri = SpotifyUri::Artist { id: SpotifyId::from_base62(id)? };
        let artist = Artist::get(&self.session, &uri).await?;
        let pictures = if artist.portrait_group.is_empty() { &artist.portraits } else { &artist.portrait_group };
        Ok(serde_json::json!({
            "id": id,
            "uri": uri.to_uri(),
            "name": artist.name,
            "images": images(pictures),
        })
        .to_string())
    }

    /// An artist's releases in `groups` (the Web API's `include_groups`:
    /// `album`, `single`, `compilation`, `appears_on`) through the playback
    /// session, shaped like one page of `/artists/{id}/albums` that holds
    /// all of them (at most `max`). The session lists each record once, its
    /// current edition; the records are read 16 at a time.
    pub async fn artist_releases(&self, id: &str, groups: &[&str], max: usize) -> Result<String> {
        use librespot_core::spotify_id::SpotifyId;
        use librespot_metadata::{Album, Artist, Metadata};
        let uri = SpotifyUri::Artist { id: SpotifyId::from_base62(id)? };
        let artist = Artist::get(&self.session, &uri).await?;
        let mut wanted: Vec<(SpotifyUri, &str)> = Vec::new();
        for group in groups {
            let list = match *group {
                "album" => &artist.albums,
                "single" => &artist.singles,
                "compilation" => &artist.compilations,
                "appears_on" => &artist.appears_on_albums,
                _ => continue,
            };
            for album in list.current_releases() {
                if !wanted.iter().any(|(seen, _)| seen == album) {
                    wanted.push((album.clone(), group));
                }
            }
        }
        wanted.truncate(max);
        let mut items: Vec<Option<serde_json::Value>> = vec![None; wanted.len()];
        for (chunk_index, chunk) in wanted.chunks(16).enumerate() {
            let mut reads = tokio::task::JoinSet::new();
            for (offset, (album_uri, _)) in chunk.iter().enumerate() {
                let session = self.session.clone();
                let album_uri = album_uri.clone();
                let index = chunk_index * 16 + offset;
                reads.spawn(async move { (index, Album::get(&session, &album_uri).await.ok()) });
            }
            while let Some(Ok((index, album))) = reads.join_next().await {
                let Some(album) = album else { continue };
                let (album_uri, group) = &wanted[index];
                let date = &album.date;
                let artists: Vec<_> = album
                    .artists
                    .iter()
                    .map(|artist| serde_json::json!({ "name": artist.name, "uri": artist.id.to_uri() }))
                    .collect();
                // The Web API calls an EP a single, and so does this answer.
                let album_type = match album.album_type {
                    librespot_metadata::album::AlbumType::SINGLE | librespot_metadata::album::AlbumType::EP => "single",
                    librespot_metadata::album::AlbumType::COMPILATION => "compilation",
                    _ => "album",
                };
                items[index] = Some(serde_json::json!({
                    "id": album_uri.to_id(),
                    "uri": album_uri.to_uri(),
                    "name": album.name,
                    "album_type": album_type,
                    "album_group": group,
                    "release_date": format!("{:04}-{:02}-{:02}", date.year(), u8::from(date.month()), date.day()),
                    "images": images(&album.covers),
                    "artists": artists,
                    "total_tracks": album.tracks().count(),
                }));
            }
        }
        let items: Vec<_> = items.into_iter().flatten().collect();
        Ok(serde_json::json!({ "items": items, "total": items.len(), "limit": items.len().max(1), "next": null })
            .to_string())
    }

    /// The account's whole playlist library from the rootlist, in Spotify's
    /// order, shaped as the Web API's `/me/playlists` items. Unlike that
    /// list it holds every playlist shared by invitation, each with
    /// `can_edit` as Spotify's permission service says, and Spotify's own.
    pub async fn library(&self) -> Result<String> {
        use librespot_metadata::playlist::attribute::PlaylistAttributes;
        use librespot_protocol::playlist4_external::SelectedListContent;
        use protobuf::Message as _;
        const PAGE: usize = 500;
        let mut playlists = Vec::new();
        let mut from = 0usize;
        loop {
            let bytes = self
                .session
                .spclient()
                .get_rootlist(from, Some(PAGE))
                .await
                .map_err(|error| anyhow!("rootlist: {error}"))?;
            let answer = SelectedListContent::parse_from_bytes(&bytes)?;
            let Some(contents) = answer.contents.into_option() else {
                break;
            };
            if contents.items.len() != contents.meta_items.len() {
                return Err(anyhow!("rootlist answered rows without their details"));
            }
            let count = contents.items.len();
            for (item, meta) in contents.items.iter().zip(&contents.meta_items) {
                let Some(id) = item.uri().strip_prefix("spotify:playlist:") else {
                    continue; // a folder's start or end
                };
                if !matches!(meta.status_code(), 0 | 200) {
                    continue;
                }
                let Ok(attributes) = PlaylistAttributes::try_from(&*meta.attributes) else {
                    continue;
                };
                let mut images: Vec<_> = attributes
                    .picture_sizes
                    .iter()
                    .filter_map(|picture| {
                        let url = image_url(&picture.url)?;
                        let width = match picture.target_name.as_str() {
                            "small" => 60,
                            "large" => 640,
                            _ => 300,
                        };
                        Some(serde_json::json!({ "url": url, "width": width }))
                    })
                    .collect();
                if images.is_empty() && !attributes.picture.is_empty() {
                    let file = librespot_core::FileId::from_raw(&attributes.picture);
                    images.push(serde_json::json!({ "url": format!("https://i.scdn.co/image/{file}") }));
                }
                let public = item
                    .attributes
                    .as_ref()
                    .filter(|attributes| attributes.has_public())
                    .map(|attributes| attributes.public());
                playlists.push(serde_json::json!({
                    "id": id,
                    "uri": item.uri(),
                    "name": attributes.name,
                    "description": attributes.description,
                    "images": images,
                    "owner": { "id": meta.owner_username() },
                    "public": public,
                    "collaborative": attributes.is_collaborative,
                    "can_edit": meta.capabilities.can_edit_items(),
                    "items": { "total": meta.length() },
                }));
            }
            if !contents.truncated() || count == 0 {
                break;
            }
            from += count;
        }
        Ok(serde_json::json!({ "items": playlists }).to_string())
    }

    /// Spotify's own transcription of a track, as the JSON its clients read
    /// (`lyrics.lines[].startTimeMs` and `.words`); `{}` when it has none.
    pub async fn lyrics(&self, track_uri: &str) -> Result<String> {
        use librespot_core::spotify_id::SpotifyId;
        use librespot_metadata::{Metadata, Track as MetadataTrack};
        let id = track_uri
            .strip_prefix("spotify:track:")
            .and_then(|id| SpotifyId::from_base62(id).ok())
            .ok_or_else(|| anyhow!("Only Spotify songs have lyrics here."))?;
        let cover = MetadataTrack::get(&self.session, &SpotifyUri::Track { id })
            .await
            .ok()
            .and_then(|track| track.album.covers.first().map(|cover| cover.id));
        let query = "format=json&vocalRemoval=false&market=from_token";
        let track = id.to_base62();
        let endpoint = match cover {
            Some(cover) => format!("/color-lyrics/v2/track/{track}/image/spotify:image:{cover}?{query}"),
            None => format!("/color-lyrics/v2/track/{track}?{query}"),
        };
        match self
            .session
            .spclient()
            .request_as_json(&reqwest::Method::GET, &endpoint, None, None)
            .await
        {
            Ok(bytes) => Ok(String::from_utf8_lossy(&bytes).into_owned()),
            Err(error) if error.kind == librespot_core::error::ErrorKind::NotFound => Ok("{}".into()),
            Err(error) => Err(anyhow!("Spotify lyrics: {error}")),
        }
    }

    /// A song's credits (performers, writers, producers) as Spotify's
    /// clients read them, or `{}` when Spotify has none.
    pub async fn credits(&self, track_uri: &str) -> Result<String> {
        let id = track_uri
            .strip_prefix("spotify:track:")
            .filter(|id| !id.is_empty() && id.chars().all(|c| c.is_ascii_alphanumeric()))
            .ok_or_else(|| anyhow!("Only Spotify songs have credits."))?;
        let endpoint = format!("/track-credits-view/v0/experimental/{id}/credits");
        match self
            .session
            .spclient()
            .request_as_json(&reqwest::Method::GET, &endpoint, None, None)
            .await
        {
            Ok(bytes) => Ok(String::from_utf8_lossy(&bytes).into_owned()),
            Err(error) if error.kind == librespot_core::error::ErrorKind::NotFound => Ok("{}".into()),
            Err(error) => Err(anyhow!("Spotify credits: {error}")),
        }
    }

    /// The songs of Spotify's radio station seeded by `seed` (a track,
    /// artist, album or playlist URI), as `{"uris":[…]}`, the seed song
    /// first. Spotify mixes a station afresh each time it is asked.
    pub async fn radio(&self, seed: &str) -> Result<String> {
        let station = format!("spotify:station:{}", seed.strip_prefix("spotify:").unwrap_or(seed));
        let context = self.session.spclient().get_context(&station).await?;
        let mut seen = std::collections::BTreeSet::new();
        let mut uris: Vec<String> = Vec::new();
        if seed.starts_with("spotify:track:") {
            seen.insert(seed.to_string());
            uris.push(seed.to_string());
        }
        for track in context.pages.iter().flat_map(|page| &page.tracks) {
            let Some(uri) = track.uri.as_deref().filter(|uri| uri.starts_with("spotify:track:")) else {
                continue;
            };
            if seen.insert(uri.to_string()) {
                uris.push(uri.to_string());
            }
        }
        if uris.len() <= 1 {
            return Err(anyhow!("Spotify has no radio for this."));
        }
        Ok(serde_json::json!({ "uris": uris }).to_string())
    }

    pub fn shutdown(&self) {
        let _ = self.spirc.shutdown();
    }

    /// Loads the song shown again when the player has stopped; whether it did.
    fn restart_stopped(&self) -> Result<bool> {
        let (track, last_load) = {
            let state = self.state.lock().unwrap();
            if !state.stopped {
                return Ok(false);
            }
            let Some(track) = state.track.as_ref().map(|track| track.uri.clone()) else {
                return Ok(false);
            };
            (track, state.last_load.clone())
        };
        let (context, uris) = match last_load {
            Some((Some(context), _)) => (Some(context), Vec::new()),
            Some((None, uris)) if uris.contains(&track) => (None, uris),
            _ => (None, vec![track.clone()]),
        };
        self.command(Command::Load { context, uris, offset: Some(track), index: None, shuffle: false, position_ms: 0 })?;
        Ok(true)
    }

    pub fn command(&self, command: Command) -> Result<()> {
        let spirc = &self.spirc;
        match command {
            // Stopped (the queue ran out, say after skipping its explicit
            // songs), librespot's play does nothing: the song shown is loaded
            // again, in what it was played from, and starts.
            Command::Toggle | Command::Play if self.restart_stopped()? => {}
            Command::Toggle => spirc.play_pause()?,
            Command::Play => spirc.play()?,
            Command::Pause => spirc.pause()?,
            Command::Next => spirc.next()?,
            Command::Prev => spirc.prev()?,
            Command::Seek { ms } => spirc.set_position_ms(ms)?,
            Command::Volume { value } => spirc.set_volume(value)?,
            Command::Shuffle { on } => spirc.shuffle(on)?,
            Command::Repeat { mode } => match mode.as_str() {
                "track" => {
                    spirc.repeat(false)?;
                    spirc.repeat_track(true)?;
                }
                "context" => {
                    spirc.repeat_track(false)?;
                    spirc.repeat(true)?;
                }
                _ => {
                    spirc.repeat_track(false)?;
                    spirc.repeat(false)?;
                }
            },
            Command::Queue { uri } => spirc.add_to_queue(SpotifyUri::from_uri(&uri)?)?,
            Command::Transfer => spirc.transfer(None)?,
            Command::Load {
                context,
                uris,
                offset,
                index,
                shuffle,
                position_ms,
            } => {
                let repeat = self.state.lock().unwrap().repeat;
                let options = LoadRequestOptions {
                    start_playing: true,
                    seek_to: position_ms,
                    playing_track: offset
                        .map(PlayingTrack::Uri)
                        .or(index.map(PlayingTrack::Index)),
                    context_options: Some(LoadContextOptions::Options(Options {
                        shuffle,
                        repeat: repeat == "context",
                        repeat_track: repeat == "track",
                    })),
                };
                self.state.lock().unwrap().last_load = Some((context.clone(), uris.clone()));
                let request = match context {
                    Some(context) => LoadRequest::from_context_uri(context, options),
                    None if !uris.is_empty() => LoadRequest::from_tracks(uris, options),
                    None => anyhow::bail!("nothing to play"),
                };
                spirc.activate()?;
                spirc.load(request)?;
            }
        }
        Ok(())
    }
}

async fn run_events(
    mut events: tokio::sync::mpsc::UnboundedReceiver<PlayerEvent>,
    state: Arc<Mutex<State>>,
) {
    while let Some(event) = events.recv().await {
        let mut state = state.lock().unwrap();
        apply_event(&mut state, event);
    }
}

fn apply_event(state: &mut State, event: PlayerEvent) {
    match event {
        PlayerEvent::Stopped { .. } => {
            state.stopped = true;
            state.playing = false;
            state.loading = false;
            state.position_ms = 0;
            state.position_at = now_ms();
        }
        PlayerEvent::Loading { position_ms, .. } => {
            state.stopped = false;
            state.loading = true;
            state.position_ms = position_ms;
            state.position_at = now_ms();
            state.error = None;
        }
        PlayerEvent::Playing { position_ms, .. } => {
            state.stopped = false;
            state.playing = true;
            state.loading = false;
            state.position_ms = position_ms;
            state.position_at = now_ms();
        }
        PlayerEvent::Paused { position_ms, .. } => {
            state.stopped = false;
            state.playing = false;
            state.loading = false;
            state.position_ms = position_ms;
            state.position_at = now_ms();
        }
        PlayerEvent::PositionChanged { position_ms, .. }
        | PlayerEvent::Seeked { position_ms, .. } => {
            state.position_ms = position_ms;
            state.position_at = now_ms();
        }
        PlayerEvent::TrackChanged { audio_item } => {
            state.track = Some(track(&audio_item));
            state.error = None;
        }
        PlayerEvent::Unavailable { .. } => {
            state.loading = false;
            state.error = Some("This song isn't available.".into());
        }
        PlayerEvent::VolumeChanged { volume } => state.volume = volume,
        PlayerEvent::ShuffleChanged { shuffle } => state.shuffle = shuffle,
        PlayerEvent::RepeatChanged { context, track } => {
            state.repeat = if track {
                "track"
            } else if context {
                "context"
            } else {
                "off"
            };
        }
        PlayerEvent::SessionClientChanged { client_name, .. } => state.active_client = client_name,
        PlayerEvent::SessionDisconnected { .. } => {
            // Another device took over: this one is no longer playing.
            state.active_client.clear();
            state.playing = false;
        }
        _ => {}
    }
}

fn track(item: &AudioItem) -> Track {
    let (artists, artist_uris, album) = match &item.unique_fields {
        UniqueFields::Track { artists, album, .. } => (
            artists.iter().map(|artist| artist.name.clone()).collect(),
            artists.iter().map(|artist| artist.id.to_uri()).collect(),
            album.clone(),
        ),
        UniqueFields::Episode { show_name, .. } => {
            (vec![show_name.clone()], Vec::new(), show_name.clone())
        }
        UniqueFields::Local { artists, album, .. } => (
            artists.iter().cloned().collect(),
            Vec::new(),
            album.clone().unwrap_or_default(),
        ),
    };
    let art_url = item
        .covers
        .iter()
        .max_by_key(|cover| cover.width)
        .map(|cover| cover.url.clone());
    Track {
        uri: item.uri.to_string(),
        title: item.name.clone(),
        artists,
        artist_uris,
        album,
        art_url,
        duration_ms: item.duration_ms,
        explicit: item.is_explicit,
    }
}

/// An image reference from the rootlist as a URL.
/// A time as the Web API writes it, `2026-12-02T15:04:05Z`.
/// librespot builds its dates from Unix timestamps, so they are in UTC.
fn iso_time(date: &librespot_core::date::Date) -> String {
    let utc = &**date;
    format!(
        "{:04}-{:02}-{:02}T{:02}:{:02}:{:02}Z",
        utc.year(),
        u8::from(utc.month()),
        utc.day(),
        utc.hour(),
        utc.minute(),
        utc.second()
    )
}

/// Pictures as the Web API lists them: `{url, width, height}`, largest first.
fn images(list: &librespot_metadata::image::Images) -> Vec<serde_json::Value> {
    let mut sorted: Vec<_> = list.iter().collect();
    sorted.sort_by_key(|image| std::cmp::Reverse(image.width));
    sorted
        .into_iter()
        .map(|image| {
            serde_json::json!({
                "url": format!("https://i.scdn.co/image/{}", image.id.to_base16()),
                "width": image.width,
                "height": image.height,
            })
        })
        .collect()
}

fn image_url(reference: &str) -> Option<String> {
    if reference.starts_with("https://") || reference.starts_with("http://") {
        return Some(reference.to_string());
    }
    reference
        .strip_prefix("spotify:image:")
        .map(|hex| format!("https://i.scdn.co/image/{hex}"))
}
