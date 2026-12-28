// Programa Linux de prova: exercita rede, threads e som pela ponte, sem conta do Spotify.
#define _GNU_SOURCE
#include <arpa/inet.h>
#include <dlfcn.h>
#include <ifaddrs.h>
#include <math.h>
#include <netdb.h>
#include <pthread.h>
#include <pulse/pulseaudio.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#define LOAD(name) __typeof__(&name) p_##name = (__typeof__(&name))dlsym(pulse, #name)

static void *thread(void *value) { *(int *)value = 1; return NULL; }

static __typeof__(&pa_threaded_mainloop_signal) p_signal;
static void answered(pa_stream *s, int ok, void *loop) { (void)s; (void)ok; p_signal(loop, 0); }
static double now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec + t.tv_nsec / 1e9;
}

int main(void) {
    setvbuf(stdout, NULL, _IOLBF, 0);
    int ran = 0;
    pthread_t t;
    if (pthread_create(&t, NULL, thread, &ran) == 0) pthread_join(t, NULL);
    printf("threads: %s\n", ran ? "ok" : "falhou");

    struct ifaddrs *interfaces = NULL;
    int count = 0;
    if (getifaddrs(&interfaces) == 0) for (struct ifaddrs *i = interfaces; i; i = i->ifa_next) count++;
    printf("enderecos de rede: %d\n", count);

    struct addrinfo hints = {.ai_socktype = SOCK_STREAM}, *found = NULL;
    int error = getaddrinfo("developer.spotify.com", "443", &hints, &found);
    int fd = error ? -1 : socket(found->ai_family, SOCK_STREAM, 0);
    printf("dns: %s\n", error ? gai_strerror(error) : "ok");
    printf("conexao: %s\n", fd >= 0 && connect(fd, found->ai_addr, found->ai_addrlen) == 0 ? "ok" : "falhou");
    if (fd >= 0) close(fd);

    void *pulse = dlopen("libpulse.so.0", RTLD_NOW);
    if (!pulse) { printf("som: %s\n", dlerror()); return 1; }
    LOAD(pa_threaded_mainloop_new); LOAD(pa_threaded_mainloop_start); LOAD(pa_threaded_mainloop_lock);
    LOAD(pa_threaded_mainloop_unlock); LOAD(pa_threaded_mainloop_get_api); LOAD(pa_context_new);
    LOAD(pa_context_connect); LOAD(pa_context_get_state); LOAD(pa_stream_new); LOAD(pa_stream_connect_playback);
    LOAD(pa_stream_get_state); LOAD(pa_stream_writable_size); LOAD(pa_stream_write); LOAD(pa_stream_get_timing_info);
    LOAD(pa_stream_cork); LOAD(pa_stream_flush); LOAD(pa_operation_unref);
    LOAD(pa_stream_update_timing_info); LOAD(pa_operation_get_state); LOAD(pa_threaded_mainloop_wait);
    p_signal = (__typeof__(p_signal))dlsym(pulse, "pa_threaded_mainloop_signal");

    pa_threaded_mainloop *loop = p_pa_threaded_mainloop_new();
    pa_context *context = p_pa_context_new(p_pa_threaded_mainloop_get_api(loop), "prova");
    p_pa_threaded_mainloop_start(loop);
    p_pa_threaded_mainloop_lock(loop);
    p_pa_context_connect(context, NULL, 0, NULL);
    p_pa_threaded_mainloop_unlock(loop);
    for (int i = 0; i < 200 && p_pa_context_get_state(context) != PA_CONTEXT_READY; i++) usleep(5000);

    pa_sample_spec spec = {PA_SAMPLE_FLOAT32LE, 44100, 2};
    pa_stream *stream = p_pa_stream_new(context, "prova", &spec, NULL);
    p_pa_threaded_mainloop_lock(loop);
    int result = p_pa_stream_connect_playback(stream, NULL, NULL, 0, NULL, NULL);
    p_pa_threaded_mainloop_unlock(loop);
    if (result) { printf("som: sem ligacao com o app\n"); return 1; }

    int frame = 0, total = 44100 * 2, paused = 0;
    for (int turns = 0; frame < total && turns < 2000; turns++) {
        p_pa_threaded_mainloop_lock(loop);
        size_t room = p_pa_stream_get_state(stream) == PA_STREAM_READY ? p_pa_stream_writable_size(stream) / 8 : 0;
        float block[1024];
        while (room && frame < total) {
            size_t n = room < 512 ? room : 512;
            if (n > (size_t)(total - frame)) n = total - frame;
            for (size_t i = 0; i < n; i++, frame++) {
                float fade = fminf(1, fminf(frame, total - frame) / 2000.f);
                block[i * 2] = block[i * 2 + 1] = 0.12f * fade * sinf(frame * 2 * (float)M_PI * 440 / 44100);
            }
            p_pa_stream_write(stream, block, n * 8, NULL, 0, PA_SEEK_RELATIVE);
            room -= n;
        }
        if (!paused && frame >= total / 2) {
            // Pausa no meio: nada pode ser perdido nem continuar tocando.
            paused = 1;
            p_pa_operation_unref(p_pa_stream_cork(stream, 1, NULL, NULL));
            p_pa_threaded_mainloop_unlock(loop);
            usleep(200000);
            p_pa_threaded_mainloop_lock(loop);
            pa_usec_t before = p_pa_stream_get_timing_info(stream)->sink_usec;
            p_pa_threaded_mainloop_unlock(loop);
            usleep(300000);
            p_pa_threaded_mainloop_lock(loop);
            printf("pausa: %s\n", before == p_pa_stream_get_timing_info(stream)->sink_usec ? "ok" : "continuou tocando");
            p_pa_operation_unref(p_pa_stream_cork(stream, 0, NULL, NULL));
        }
        p_pa_threaded_mainloop_unlock(loop);
        usleep(5000);
    }
    usleep(1500000);

    // Ritmo: 3 s de silêncio em blocos de 10 ms, consultando o tempo duas vezes por bloco, como um player faz.
    static float quiet[441 * 2];
    double slowest = 0, begin = now();
    for (int i = 0; i < 300; i++) {
        p_pa_threaded_mainloop_lock(loop);
        while (p_pa_stream_writable_size(stream) < sizeof quiet) {
            p_pa_threaded_mainloop_unlock(loop);
            usleep(2000);
            p_pa_threaded_mainloop_lock(loop);
        }
        double asked = now();
        for (int k = 0; k < 2; k++) {
            pa_operation *o = p_pa_stream_update_timing_info(stream, answered, loop);
            while (p_pa_operation_get_state(o) == PA_OPERATION_RUNNING) p_pa_threaded_mainloop_wait(loop);
            p_pa_operation_unref(o);
        }
        double took = now() - asked;
        if (took > slowest) slowest = took;
        p_pa_stream_write(stream, quiet, sizeof quiet, NULL, 0, PA_SEEK_RELATIVE);
        p_pa_threaded_mainloop_unlock(loop);
    }
    printf("ritmo: 3 s de som entregues em %.2f s, pior resposta %.1f ms\n", now() - begin, slowest * 1000);
    usleep(800000);
    p_pa_threaded_mainloop_lock(loop);
    const pa_timing_info *timing = p_pa_stream_get_timing_info(stream);
    printf("som: %.2f s entregues, %.0f ms na fila\n", timing->read_index / 8.0 / 44100, timing->sink_usec / 1000.0);
    // Salto: o que foi entregue e não tocou precisa ser descartado.
    static float silence[44100 * 2 / 4];
    p_pa_stream_write(stream, silence, sizeof silence, NULL, 0, PA_SEEK_RELATIVE);
    p_pa_threaded_mainloop_unlock(loop);
    usleep(50000);
    p_pa_threaded_mainloop_lock(loop);
    p_pa_operation_unref(p_pa_stream_flush(stream, NULL, NULL));
    p_pa_threaded_mainloop_unlock(loop);
    usleep(100000);
    p_pa_threaded_mainloop_lock(loop);
    printf("salto: %.0f ms na fila\n", p_pa_stream_get_timing_info(stream)->sink_usec / 1000.0);
    p_pa_threaded_mainloop_unlock(loop);
    return 0;
}
