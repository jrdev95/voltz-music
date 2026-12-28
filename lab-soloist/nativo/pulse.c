// libpulse.so.0 mínima: oferece as funções que o Soloist procura e entrega o som ao app,
// que o toca com AudioTrack. Não há servidor PulseAudio; os retornos saem da thread do laço.
#define _GNU_SOURCE
#include <errno.h>
#include <pthread.h>
#include <pulse/pulseaudio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>
#include "ponte.h"

#define TICK_NS 5000000L
#define CHUNK 4096

struct pa_operation { int refs; pa_operation_state_t state; };

struct event {
    struct event *next;
    void (*run)(struct event *);
    pa_context *context;
    pa_stream *stream;
    void *callback, *user;
    pa_operation *operation;
    int value;
};

struct pa_threaded_mainloop {
    pa_mainloop_api api;
    pthread_mutex_t lock;
    pthread_cond_t signal, wake;
    pthread_t thread;
    int running;
    struct event *first, **tail;
    pa_context *context;
};

struct pa_context {
    int refs;
    pa_threaded_mainloop *loop;
    pa_context_state_t state;
    pa_context_notify_cb_t state_cb; void *state_user;
    pa_context_subscribe_cb_t subscribe_cb; void *subscribe_user;
    pa_cvolume volume;
    pa_stream *stream;
};

struct pa_stream {
    int refs;
    pa_context *context;
    pa_sample_spec spec;
    pa_stream_state_t state;
    pa_stream_notify_cb_t state_cb, started_cb, underflow_cb;
    void *state_user, *started_user, *underflow_user;
    int corked, playing, socket;
    char *ring; size_t size, start, used, target;
    char *out; size_t out_used, out_sent, out_size;
    int64_t written, sent, played, window;
    pa_timing_info timing;
};

struct pa_proplist { int unused; };

static uint32_t next_index = 1;

// ---- Laço ----

static void push(pa_threaded_mainloop *loop, struct event value) {
    struct event *e = malloc(sizeof *e);
    if (!e) return;
    *e = value;
    e->next = NULL;
    if (e->operation) e->operation->refs++;
    if (e->context) e->context->refs++;
    if (e->stream) e->stream->refs++;
    *loop->tail = e;
    loop->tail = &e->next;
    // Quem pediu costuma ficar parado até a resposta: atender já, sem esperar o próximo ciclo.
    pthread_cond_signal(&loop->wake);
}

static void pump(pa_stream *s);

static void *run_loop(void *argument) {
    pa_threaded_mainloop *loop = argument;
    // Em segundo plano o Android junta despertares em até 50 ms; para som isso é tempo demais.
    prctl(PR_SET_TIMERSLACK, 100000UL);
    pthread_mutex_lock(&loop->lock);
    while (loop->running) {
        while (loop->first) {
            struct event *e = loop->first;
            loop->first = e->next;
            if (!loop->first) loop->tail = &loop->first;
            if (e->operation) e->operation->state = PA_OPERATION_DONE;
            e->run(e);
            if (e->operation) pa_operation_unref(e->operation);
            if (e->stream) pa_stream_unref(e->stream);
            if (e->context) pa_context_unref(e->context);
            free(e);
        }
        if (loop->context && loop->context->stream) pump(loop->context->stream);
        if (loop->first) continue;
        struct timespec until;
        clock_gettime(CLOCK_MONOTONIC, &until);
        until.tv_nsec += TICK_NS;
        if (until.tv_nsec >= 1000000000L) { until.tv_sec++; until.tv_nsec -= 1000000000L; }
        pthread_cond_clockwait(&loop->wake, &loop->lock, CLOCK_MONOTONIC, &until);
    }
    pthread_mutex_unlock(&loop->lock);
    return NULL;
}

pa_threaded_mainloop *pa_threaded_mainloop_new(void) {
    pa_threaded_mainloop *loop = calloc(1, sizeof *loop);
    if (!loop) return NULL;
    pthread_mutexattr_t attributes;
    pthread_mutexattr_init(&attributes);
    pthread_mutexattr_settype(&attributes, PTHREAD_MUTEX_RECURSIVE);
    pthread_mutex_init(&loop->lock, &attributes);
    pthread_cond_init(&loop->signal, NULL);
    pthread_cond_init(&loop->wake, NULL);
    loop->tail = &loop->first;
    loop->api.userdata = loop;
    return loop;
}
int pa_threaded_mainloop_start(pa_threaded_mainloop *loop) {
    loop->running = 1;
    if (pthread_create(&loop->thread, NULL, run_loop, loop) == 0) return 0;
    loop->running = 0;
    return -1;
}
void pa_threaded_mainloop_stop(pa_threaded_mainloop *loop) {
    pthread_mutex_lock(&loop->lock);
    int was_running = loop->running;
    loop->running = 0;
    pthread_mutex_unlock(&loop->lock);
    if (was_running) pthread_join(loop->thread, NULL);
}
void pa_threaded_mainloop_free(pa_threaded_mainloop *loop) {
    pa_threaded_mainloop_stop(loop);
    free(loop);
}
void pa_threaded_mainloop_lock(pa_threaded_mainloop *loop) { pthread_mutex_lock(&loop->lock); }
void pa_threaded_mainloop_unlock(pa_threaded_mainloop *loop) { pthread_mutex_unlock(&loop->lock); }
void pa_threaded_mainloop_wait(pa_threaded_mainloop *loop) { pthread_cond_wait(&loop->signal, &loop->lock); }
void pa_threaded_mainloop_signal(pa_threaded_mainloop *loop, int wait_for_accept) {
    (void)wait_for_accept;
    pthread_cond_broadcast(&loop->signal);
}
pa_mainloop_api *pa_threaded_mainloop_get_api(pa_threaded_mainloop *loop) { return &loop->api; }

// ---- Operações ----

static pa_operation *operation(pa_context *c, pa_stream *s, void (*run)(struct event *), void *callback, void *user, int value) {
    pa_operation *o = calloc(1, sizeof *o);
    if (!o) return NULL;
    o->refs = 1;
    push(c->loop, (struct event){.run = run, .context = c, .stream = s, .callback = callback, .user = user, .operation = o, .value = value});
    return o;
}
pa_operation_state_t pa_operation_get_state(const pa_operation *o) { return o->state; }
void pa_operation_unref(pa_operation *o) { if (--o->refs == 0) free(o); }

static void context_done(struct event *e) { if (e->callback) ((pa_context_success_cb_t)e->callback)(e->context, 1, e->user); }
static void stream_done(struct event *e) { if (e->callback) ((pa_stream_success_cb_t)e->callback)(e->stream, 1, e->user); }

// ---- Contexto ----

static void context_state(struct event *e) {
    pa_context *c = e->context;
    if (c->state == PA_CONTEXT_TERMINATED) return;
    c->state = e->value;
    if (c->state_cb) c->state_cb(c, c->state_user);
}
pa_context *pa_context_new(pa_mainloop_api *api, const char *name) {
    (void)name;
    pa_context *c = calloc(1, sizeof *c);
    if (!c) return NULL;
    c->refs = 1;
    c->loop = api->userdata;
    c->state = PA_CONTEXT_UNCONNECTED;
    pa_cvolume_set(&c->volume, 2, PA_VOLUME_NORM);
    return c;
}
int pa_context_connect(pa_context *c, const char *server, pa_context_flags_t flags, const pa_spawn_api *api) {
    (void)server; (void)flags; (void)api;
    c->loop->context = c;
    c->state = PA_CONTEXT_CONNECTING;
    push(c->loop, (struct event){.run = context_state, .context = c, .value = PA_CONTEXT_READY});
    return 0;
}
void pa_context_disconnect(pa_context *c) {
    c->state = PA_CONTEXT_TERMINATED;
    if (c->loop->context == c) c->loop->context = NULL;
}
void pa_context_unref(pa_context *c) {
    if (--c->refs) return;
    if (c->loop->context == c) c->loop->context = NULL;
    free(c);
}
int pa_context_errno(const pa_context *c) { (void)c; return PA_OK; }
pa_context_state_t pa_context_get_state(const pa_context *c) { return c->state; }
void pa_context_set_state_callback(pa_context *c, pa_context_notify_cb_t cb, void *user) { c->state_cb = cb; c->state_user = user; }
void pa_context_set_subscribe_callback(pa_context *c, pa_context_subscribe_cb_t cb, void *user) { c->subscribe_cb = cb; c->subscribe_user = user; }
pa_operation *pa_context_subscribe(pa_context *c, pa_subscription_mask_t mask, pa_context_success_cb_t cb, void *user) {
    (void)mask;
    return operation(c, NULL, context_done, cb, user, 0);
}
static void sink_input_info(struct event *e) {
    pa_sink_input_info info = {.index = e->value, .name = "Player", .volume = e->context->volume, .has_volume = 1, .volume_writable = 1};
    if (e->context->stream) info.sample_spec = e->context->stream->spec;
    pa_sink_input_info_cb_t callback = (pa_sink_input_info_cb_t)e->callback;
    if (!callback) return;
    callback(e->context, &info, 0, e->user);
    callback(e->context, NULL, 1, e->user);
}
pa_operation *pa_context_get_sink_input_info(pa_context *c, uint32_t index, pa_sink_input_info_cb_t cb, void *user) {
    return operation(c, NULL, sink_input_info, cb, user, index);
}

// ---- Transporte ----

static void enqueue(pa_stream *s, uint32_t type, const void *data, uint32_t length) {
    size_t need = s->out_used + sizeof(struct msg_header) + length;
    if (need > s->out_size) {
        char *bigger = realloc(s->out, need * 2);
        if (!bigger) return;
        s->out = bigger;
        s->out_size = need * 2;
    }
    struct msg_header header = {type, length};
    memcpy(s->out + s->out_used, &header, sizeof header);
    if (length) memcpy(s->out + s->out_used + sizeof header, data, length);
    s->out_used = need;
}
static int drain(pa_stream *s) {
    while (s->out_sent < s->out_used) {
        ssize_t n = send(s->socket, s->out + s->out_sent, s->out_used - s->out_sent, MSG_DONTWAIT | MSG_NOSIGNAL);
        if (n < 0) return errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR ? 0 : -1;
        s->out_sent += n;
    }
    s->out_used = s->out_sent = 0;
    return 1;
}
static void send_volume(pa_stream *s) {
    float gain = (float)pa_cvolume_avg(&s->context->volume) / PA_VOLUME_NORM;
    gain = gain * gain * gain;  // curva cúbica do PulseAudio
    enqueue(s, MSG_VOLUME, &gain, sizeof gain);
}
static void set_stream_state(pa_stream *s, pa_stream_state_t state) {
    s->state = state;
    if (s->state_cb) s->state_cb(s, s->state_user);
}

static void pump(pa_stream *s) {
    if (s->state != PA_STREAM_READY) return;
    struct position_report report;
    while (recv(s->socket, &report, sizeof report, MSG_DONTWAIT | MSG_WAITALL) == sizeof report) {
        s->played = report.played;
        // Um pouco além do que cabe na saída: mais que isso atrasaria pausa e salto.
        s->window = report.capacity + pa_bytes_per_second(&s->spec) / 50;
    }

    int status;
    while ((status = drain(s)) == 1 && !s->corked && s->used && s->sent - s->played < s->window) {
        size_t frame = pa_frame_size(&s->spec);
        size_t count = s->used < CHUNK ? s->used : CHUNK;
        if (count > s->size - s->start) count = s->size - s->start;
        count -= count % frame;
        enqueue(s, MSG_DATA, s->ring + s->start, count);
        s->start = (s->start + count) % s->size;
        s->used -= count;
        s->sent += count;
        if (!s->playing) {
            s->playing = 1;
            if (s->started_cb) s->started_cb(s, s->started_user);
        }
    }
    if (status < 0) { set_stream_state(s, PA_STREAM_FAILED); return; }
    // Só é falta de som quando o que já foi entregue ao app também acabou.
    if (s->playing && !s->corked && !s->used && s->played >= s->sent) {
        s->playing = 0;
        if (s->underflow_cb) s->underflow_cb(s, s->underflow_user);
    }
}

static void volume_changed(struct event *e) {
    pa_context *c = e->context;
    context_done(e);
    if (c->subscribe_cb) c->subscribe_cb(c, PA_SUBSCRIPTION_EVENT_SINK_INPUT | PA_SUBSCRIPTION_EVENT_CHANGE, e->value, c->subscribe_user);
}
pa_operation *pa_context_set_sink_input_volume(pa_context *c, uint32_t index, const pa_cvolume *volume, pa_context_success_cb_t cb, void *user) {
    c->volume = *volume;
    if (c->stream && c->stream->socket >= 0) send_volume(c->stream);
    return operation(c, NULL, volume_changed, cb, user, index);
}

// ---- Fluxo de som ----

static void stream_ready(struct event *e) { if (e->stream->state == PA_STREAM_CREATING) set_stream_state(e->stream, PA_STREAM_READY); }

pa_stream *pa_stream_new(pa_context *c, const char *name, const pa_sample_spec *spec, const pa_channel_map *map) {
    (void)name; (void)map;
    pa_stream *s = calloc(1, sizeof *s);
    if (!s) return NULL;
    s->refs = 1;
    s->context = c;
    c->refs++;
    s->spec = *spec;
    s->socket = -1;
    s->state = PA_STREAM_UNCONNECTED;
    return s;
}
pa_stream *pa_stream_new_with_proplist(pa_context *c, const char *name, const pa_sample_spec *spec, const pa_channel_map *map, pa_proplist *p) {
    (void)p;
    return pa_stream_new(c, name, spec, map);
}
int pa_stream_connect_playback(pa_stream *s, const char *device, const pa_buffer_attr *attr, pa_stream_flags_t flags, const pa_cvolume *volume, pa_stream *sync) {
    (void)device; (void)sync;
    size_t frame = pa_frame_size(&s->spec), second = pa_bytes_per_second(&s->spec);
    if (!frame || (s->socket = connect_abstract(ENV_AUDIO_SOCKET)) < 0) return -1;
    int buffer = 32768;
    setsockopt(s->socket, SOL_SOCKET, SO_SNDBUF, &buffer, sizeof buffer);
    s->target = attr && attr->tlength != (uint32_t)-1 && attr->tlength ? attr->tlength : second / 2;
    s->target -= s->target % frame;
    s->size = s->target * 4;
    s->ring = malloc(s->size);
    if (!s->ring) return -1;
    if (volume) s->context->volume = *volume;
    s->corked = !!(flags & PA_STREAM_START_CORKED);
    uint32_t format[3] = {s->spec.format, s->spec.rate, s->spec.channels};
    enqueue(s, MSG_FORMAT, format, sizeof format);
    send_volume(s);
    if (s->corked) enqueue(s, MSG_PAUSE, NULL, 0);
    s->context->stream = s;
    s->state = PA_STREAM_CREATING;
    push(s->context->loop, (struct event){.run = stream_ready, .context = s->context, .stream = s});
    return 0;
}
int pa_stream_disconnect(pa_stream *s) {
    if (s->context->stream == s) s->context->stream = NULL;
    if (s->socket >= 0) close(s->socket);
    s->socket = -1;
    set_stream_state(s, PA_STREAM_TERMINATED);
    return 0;
}
void pa_stream_unref(pa_stream *s) {
    if (--s->refs) return;
    if (s->context->stream == s) s->context->stream = NULL;
    if (s->socket >= 0) close(s->socket);
    pa_context_unref(s->context);
    free(s->ring);
    free(s->out);
    free(s);
}
pa_stream_state_t pa_stream_get_state(const pa_stream *s) { return s->state; }
uint32_t pa_stream_get_index(const pa_stream *s) { (void)s; return next_index; }
int pa_stream_is_corked(const pa_stream *s) { return s->corked; }
void pa_stream_set_state_callback(pa_stream *s, pa_stream_notify_cb_t cb, void *user) { s->state_cb = cb; s->state_user = user; }
void pa_stream_set_started_callback(pa_stream *s, pa_stream_notify_cb_t cb, void *user) { s->started_cb = cb; s->started_user = user; }
void pa_stream_set_underflow_callback(pa_stream *s, pa_stream_notify_cb_t cb, void *user) { s->underflow_cb = cb; s->underflow_user = user; }

size_t pa_stream_writable_size(const pa_stream *s) {
    if (s->state != PA_STREAM_READY) return (size_t)-1;
    return s->used >= s->target ? 0 : s->target - s->used;
}
int pa_stream_write(pa_stream *s, const void *data, size_t count, pa_free_cb_t free_cb, int64_t offset, pa_seek_mode_t seek) {
    (void)offset; (void)seek;
    if (s->state != PA_STREAM_READY || count > s->size - s->used) return -PA_ERR_INVALID;
    size_t end = (s->start + s->used) % s->size, first = count < s->size - end ? count : s->size - end;
    memcpy(s->ring + end, data, first);
    memcpy(s->ring, (const char *)data + first, count - first);
    s->used += count;
    s->written += count;
    pthread_cond_signal(&s->context->loop->wake);
    if (free_cb) free_cb((void *)data);
    return 0;
}
pa_operation *pa_stream_cork(pa_stream *s, int corked, pa_stream_success_cb_t cb, void *user) {
    if (s->corked != !!corked) {
        s->corked = !!corked;
        enqueue(s, corked ? MSG_PAUSE : MSG_RESUME, NULL, 0);
    }
    return operation(s->context, s, stream_done, cb, user, 0);
}
pa_operation *pa_stream_flush(pa_stream *s, pa_stream_success_cb_t cb, void *user) {
    s->written -= s->used;
    s->start = s->used = 0;
    s->playing = 0;
    enqueue(s, MSG_FLUSH, NULL, 0);
    return operation(s->context, s, stream_done, cb, user, 0);
}
pa_operation *pa_stream_update_timing_info(pa_stream *s, pa_stream_success_cb_t cb, void *user) {
    return operation(s->context, s, stream_done, cb, user, 0);
}
const pa_timing_info *pa_stream_get_timing_info(pa_stream *s) {
    int64_t waiting = s->sent > s->played ? s->sent - s->played : 0;
    s->timing = (pa_timing_info){
        .synchronized_clocks = 1,
        .sink_usec = pa_bytes_to_usec(waiting, &s->spec),
        .playing = s->playing && !s->corked,
        .write_index = s->written,
        .read_index = s->sent,
    };
    gettimeofday(&s->timing.timestamp, NULL);
    return &s->timing;
}

// ---- Utilidades ----

size_t pa_frame_size(const pa_sample_spec *spec) {
    static const uint8_t sizes[] = {1, 1, 1, 2, 2, 4, 4, 4, 4, 3, 3, 4, 4};
    return spec->format >= 0 && (size_t)spec->format < sizeof sizes ? sizes[spec->format] * (size_t)spec->channels : 0;
}
size_t pa_bytes_per_second(const pa_sample_spec *spec) { return pa_frame_size(spec) * spec->rate; }
pa_usec_t pa_bytes_to_usec(uint64_t length, const pa_sample_spec *spec) {
    return length / pa_frame_size(spec) * PA_USEC_PER_SEC / spec->rate;
}
size_t pa_usec_to_bytes(pa_usec_t time, const pa_sample_spec *spec) {
    return time * spec->rate / PA_USEC_PER_SEC * pa_frame_size(spec);
}
pa_volume_t pa_cvolume_avg(const pa_cvolume *volume) {
    uint64_t sum = 0;
    for (int i = 0; i < volume->channels; i++) sum += volume->values[i];
    return volume->channels ? sum / volume->channels : PA_VOLUME_MUTED;
}
pa_cvolume *pa_cvolume_set(pa_cvolume *volume, unsigned channels, pa_volume_t value) {
    volume->channels = channels;
    for (unsigned i = 0; i < channels; i++) volume->values[i] = value;
    return volume;
}
struct timeval *pa_gettimeofday(struct timeval *now) { gettimeofday(now, NULL); return now; }
pa_usec_t pa_timeval_diff(const struct timeval *a, const struct timeval *b) {
    int64_t difference = (a->tv_sec - b->tv_sec) * 1000000LL + a->tv_usec - b->tv_usec;
    return difference < 0 ? -difference : difference;
}
const char *pa_strerror(int error) { return error == PA_OK ? "OK" : "Erro na ponte de som"; }
pa_proplist *pa_proplist_new(void) { return calloc(1, sizeof(pa_proplist)); }
void pa_proplist_free(pa_proplist *p) { free(p); }
int pa_proplist_sets(pa_proplist *p, const char *key, const char *value) { (void)p; (void)key; (void)value; return 0; }
