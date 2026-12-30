//! Manda silêncio pela ponte de som, com pausa e descarte, e conta quanto tempo levou.

#[allow(dead_code)]
mod som;

use std::sync::Arc;
use std::sync::atomic::Ordering;
use std::time::Instant;

use librespot_playback::audio_backend::Sink;
use librespot_playback::convert::Converter;
use librespot_playback::decoder::AudioPacket;

fn main() {
    let signals = Arc::new(som::Signals::default());
    let mut sink = som::BridgeSink::new(std::env::args().nth(1).expect("nome da ponte"), signals.clone());
    let mut converter = Converter::new(None);
    let mut second = |sink: &mut som::BridgeSink| {
        for _ in 0..50 {
            sink.write(AudioPacket::Samples(vec![0.0; 882 * 2]), &mut converter).expect("som aceito");
        }
    };

    let start = Instant::now();
    sink.start().expect("ponte aberta");
    second(&mut sink);
    second(&mut sink);
    // Parar sem pausa espera o resto tocar: é o fim da lista.
    sink.stop().expect("parada");
    println!("tocar ms: {}", start.elapsed().as_millis());

    sink.start().expect("volta");
    second(&mut sink);
    let start = Instant::now();
    signals.paused.store(true, Ordering::Release);
    sink.stop().expect("pausa");
    println!("pausar ms: {}", start.elapsed().as_millis());

    signals.discard.store(true, Ordering::Release);
    sink.start().expect("depois de pular");
    second(&mut sink);
    sink.stop().expect("fim");
    println!("fim");
}
