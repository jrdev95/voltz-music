//! Eventos no mesmo formato do Soloist, para o app não precisar saber qual dos dois está tocando.

use std::time::{SystemTime, UNIX_EPOCH};

use librespot_metadata::Track;
use librespot_metadata::audio::{AudioFileFormat, AudioFiles, AudioItem, UniqueFields};
use serde_json::{Value, json};

pub fn emit(event: Value) {
    println!("{event}");
}

pub fn position(position_ms: u32, playing: bool) -> Value {
    let now = SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_millis() as u64);
    json!({ "position_ms": position_ms, "timestamp_ms": now, "speed": if playing { 1 } else { 0 } })
}

/// Artista ou álbum, só com o nome.
pub fn named(name: &str) -> Value {
    json!({ "entity": { "decorations": { "identity": { "name": name } } } })
}

pub fn item(track: &AudioItem) -> Value {
    let (artists, album): (Vec<String>, Option<String>) = match &track.unique_fields {
        UniqueFields::Track { artists, album, .. } => (artists.iter().map(|a| a.name.clone()).collect(), Some(album.clone())),
        UniqueFields::Local { artists, album, .. } => (artists.iter().cloned().collect(), album.clone()),
        UniqueFields::Episode { show_name, .. } => (vec![show_name.clone()], None),
    };
    let covers = track.covers.iter().map(|c| cover(&c.url, c.width)).collect();
    entity(&track.uri, &track.name, artists, album.as_deref(), covers, track.duration_ms)
}

/// Uma música da fila, que ainda não foi aberta para tocar.
pub fn track_item(uri: &str, track: &Track) -> Value {
    let artists = track.artists_with_role.iter().map(|a| a.name.clone()).collect();
    let covers = track.album.covers.iter().map(|c| cover(&format!("https://i.scdn.co/image/{}", c.id), c.width)).collect();
    entity(uri, &track.name, artists, Some(&track.album.name), covers, track.duration.max(0) as u32)
}

fn cover(url: &str, width: i32) -> Value {
    json!({ "url": url, "size": if width >= 600 { "large" } else if width >= 200 { "default" } else { "small" } })
}

fn entity(uri: &str, name: &str, artists: Vec<String>, album: Option<&str>, covers: Vec<Value>, duration_ms: u32) -> Value {
    json!({
        "uri": uri,
        "decorations": {
            "identity": { "name": name },
            "creators": artists.iter().map(|a| named(a)).collect::<Vec<_>>(),
            "parent": album.map(named),
            "visual_identity": { "cover": covers },
            "playback": { "duration_ms": duration_ms },
        },
    })
}

/// O arquivo que o librespot escolhe: o primeiro destes que a música tiver, a mesma ordem de player.rs para 320.
pub fn quality(files: &AudioFiles) -> Option<Value> {
    use AudioFileFormat::*;
    let order = [
        (OGG_VORBIS_320, "very_high", "Ogg Vorbis", 320),
        (MP3_320, "very_high", "MP3", 320),
        (MP3_256, "very_high", "MP3", 256),
        (OGG_VORBIS_160, "high", "Ogg Vorbis", 160),
        (MP3_160, "high", "MP3", 160),
        (OGG_VORBIS_96, "normal", "Ogg Vorbis", 96),
        (MP3_96, "normal", "MP3", 96),
    ];
    let (_, tier, codec, kbps) = order.into_iter().find(|(format, ..)| files.contains_key(format))?;
    Some(json!({ "tier": tier, "codec": codec, "kbps": kbps }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tells_the_best_file_of_the_song() {
        let files = |formats: &[AudioFileFormat]| AudioFiles(formats.iter().map(|f| (*f, librespot_core::FileId::from_raw(&[0; 20]))).collect());
        assert_eq!(quality(&files(&[AudioFileFormat::OGG_VORBIS_96, AudioFileFormat::OGG_VORBIS_320])).unwrap()["kbps"], 320);
        assert_eq!(quality(&files(&[AudioFileFormat::OGG_VORBIS_160, AudioFileFormat::FLAC_FLAC])).unwrap()["kbps"], 160);
        assert!(quality(&files(&[])).is_none());
    }
}
