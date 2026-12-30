//! Entrega o som ao app pela mesma ponte do Soloist. O protocolo está em `ponte.h`.

use std::io::{Read, Write};
use std::os::android::net::SocketAddrExt;
use std::os::unix::net::{SocketAddr, UnixStream};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use librespot_playback::audio_backend::{Sink, SinkError, SinkResult};
use librespot_playback::convert::Converter;
use librespot_playback::decoder::AudioPacket;
use librespot_playback::mixer::VolumeGetter;
use librespot_playback::{NUM_CHANNELS, SAMPLE_RATE};

const FORMAT: u32 = 1;
const DATA: u32 = 2;
const PAUSE: u32 = 3;
const RESUME: u32 = 4;
const FLUSH: u32 = 5;
/// pa_sample_format_t: ponto flutuante de 32 bits.
const FLOAT32: u32 = 5;
const BYTES_PER_SECOND: u64 = SAMPLE_RATE as u64 * NUM_CHANNELS as u64 * 4;
/// Som adiantado: o bastante para não falhar, pouco para pausar e pular na hora.
const AHEAD: u64 = BYTES_PER_SECOND * 3 / 10;

/// 1 dB a menos em tudo. Entre uma amostra e outra a onda passa um pouco do pico medido, e a passagem de 44,1 para
/// 48 kHz do Android cortaria essa parte.
pub struct Headroom;

impl VolumeGetter for Headroom {
    fn attenuation_factor(&self) -> f64 {
        0.891_250_938
    }
}

/// O que os comandos avisam ao som.
#[derive(Default)]
pub struct Signals {
    /// O que já foi enviado não interessa mais: a pessoa pulou de música ou de ponto.
    pub discard: AtomicBool,
    /// A pessoa pausou. Sem isto, a parada é o fim da lista, e o resto do som ainda deve sair.
    pub paused: AtomicBool,
}

#[derive(Default)]
struct Progress {
    played: AtomicU64,
    buffer: AtomicU64,
    lost: AtomicBool,
}

pub struct BridgeSink {
    name: String,
    signals: Arc<Signals>,
    output: Option<UnixStream>,
    progress: Arc<Progress>,
    written: u64,
}

impl BridgeSink {
    pub fn new(name: String, signals: Arc<Signals>) -> Self {
        Self { name, signals, output: None, progress: Arc::default(), written: 0 }
    }

    fn open(&mut self) -> std::io::Result<()> {
        let stream = UnixStream::connect_addr(&SocketAddr::from_abstract_name(&self.name)?)?;
        let mut reports = stream.try_clone()?;
        let progress = Arc::new(Progress::default());
        self.progress = progress.clone();
        self.written = 0;
        // A ponte informa a posição o tempo todo. Sem ninguém lendo, ela pararia.
        std::thread::spawn(move || {
            let mut report = [0u8; 16];
            while reports.read_exact(&mut report).is_ok() {
                progress.played.store(u64::from_le_bytes(report[..8].try_into().unwrap()), Ordering::Release);
                progress.buffer.store(u64::from_le_bytes(report[8..].try_into().unwrap()), Ordering::Release);
            }
            progress.lost.store(true, Ordering::Release);
        });
        self.output = Some(stream);
        let format: Vec<u8> = [FLOAT32, SAMPLE_RATE, NUM_CHANNELS as u32].iter().flat_map(|v| v.to_le_bytes()).collect();
        self.message(FORMAT, &format)
    }

    fn message(&mut self, kind: u32, body: &[u8]) -> std::io::Result<()> {
        let Some(output) = &mut self.output else { return Err(std::io::ErrorKind::NotConnected.into()) };
        let mut message = Vec::with_capacity(8 + body.len());
        message.extend_from_slice(&kind.to_le_bytes());
        message.extend_from_slice(&(body.len() as u32).to_le_bytes());
        message.extend_from_slice(body);
        let sent = output.write_all(&message);
        if sent.is_err() {
            self.output = None;
        }
        sent
    }

    fn pending(&self) -> u64 {
        self.written.saturating_sub(self.progress.played.load(Ordering::Acquire))
    }

    /// Espera o som tocar até restarem `target` bytes. O limite evita travar se a ponte parar.
    fn wait(&self, target: impl Fn(&Progress) -> u64, limit: Duration) {
        let start = Instant::now();
        while self.pending() > target(&self.progress)
            && !self.progress.lost.load(Ordering::Acquire)
            && !self.signals.discard.load(Ordering::Acquire)
            && !self.signals.paused.load(Ordering::Acquire)
            && start.elapsed() < limit
        {
            std::thread::sleep(Duration::from_millis(5));
        }
    }

    fn discard_if_asked(&mut self) -> std::io::Result<()> {
        if self.signals.discard.swap(false, Ordering::AcqRel) { self.message(FLUSH, &[]) } else { Ok(()) }
    }
}

impl Sink for BridgeSink {
    fn start(&mut self) -> SinkResult<()> {
        if self.progress.lost.load(Ordering::Acquire) {
            self.output = None;
        }
        if self.output.is_none() {
            self.open().map_err(|e| SinkError::ConnectionRefused(e.to_string()))?;
        }
        self.signals.paused.store(false, Ordering::Release);
        self.discard_if_asked()
            .and_then(|_| self.message(RESUME, &[]))
            .map_err(|e| SinkError::StateChange(e.to_string()))
    }

    fn stop(&mut self) -> SinkResult<()> {
        self.wait(|_| 0, Duration::from_millis(1_000));
        self.message(PAUSE, &[]).map_err(|e| SinkError::StateChange(e.to_string()))
    }

    fn write(&mut self, packet: AudioPacket, converter: &mut Converter) -> SinkResult<()> {
        let AudioPacket::Samples(samples) = packet else { return Err(SinkError::InvalidParams("som comprimido".into())) };
        let body: Vec<u8> = converter.f64_to_f32(&samples).iter().flat_map(|s| s.to_le_bytes()).collect();
        self.discard_if_asked()
            .and_then(|_| self.message(DATA, &body))
            .map_err(|e| SinkError::OnWrite(e.to_string()))?;
        self.written += body.len() as u64;
        self.wait(|p| AHEAD.max(p.buffer.load(Ordering::Acquire) * 5 / 4), Duration::from_millis(2_000));
        Ok(())
    }
}
