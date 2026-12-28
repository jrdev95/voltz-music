// Faz um programa Linux comum (glibc) rodar dentro das restrições de um app Android.
// O programa não é alterado: esta biblioteca entra na frente de algumas funções da glibc.
#define _GNU_SOURCE
#include <arpa/inet.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <netdb.h>
#include <netinet/in.h>
#include <pthread.h>
#include <signal.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <sys/un.h>
#include <time.h>
#include <ucontext.h>
#include <unistd.h>
#include "ponte.h"

#define NEXT(name) ((__typeof__(&name))dlsym(RTLD_NEXT, #name))

// ---- Chamadas de sistema bloqueadas: o Android envia SIGSYS; respondemos "não existe" ----

static char seen[1024];

static void log_blocked(long nr) {
    if (nr < 0 || nr >= (long)sizeof seen || seen[nr]) return;
    seen[nr] = 1;
    char text[] = "[ponte] chamada bloqueada 0000\n";
    for (int i = 0; i < 4; i++, nr /= 10) text[sizeof text - 3 - i] = '0' + nr % 10;
    syscall(SYS_write, 2, text, sizeof text - 1);
}

#if defined(__x86_64__)
// Só para testes no emulador: o x86_64 tem versões antigas das chamadas, que o Android bloqueia.
static long raw(long nr, long a, long b, long c, long d, long e) {
    register long r10 __asm__("r10") = d;
    register long r8 __asm__("r8") = e;
    long r;
    __asm__ volatile("syscall" : "=a"(r) : "a"(nr), "D"(a), "S"(b), "d"(c), "r"(r10), "r"(r8) : "rcx", "r11", "memory");
    return r;
}
static long translate(long nr, long a, long b, long c, long d) {
    switch (nr) {
        case SYS_open: return raw(SYS_openat, AT_FDCWD, a, b, c, 0);
        case SYS_stat: return raw(SYS_newfstatat, AT_FDCWD, a, b, 0, 0);
        case SYS_lstat: return raw(SYS_newfstatat, AT_FDCWD, a, b, AT_SYMLINK_NOFOLLOW, 0);
        case SYS_access: return raw(SYS_faccessat, AT_FDCWD, a, b, 0, 0);
        case SYS_readlink: return raw(SYS_readlinkat, AT_FDCWD, a, b, c, 0);
        case SYS_mkdir: return raw(SYS_mkdirat, AT_FDCWD, a, b, 0, 0);
        case SYS_unlink: return raw(SYS_unlinkat, AT_FDCWD, a, 0, 0, 0);
        case SYS_rmdir: return raw(SYS_unlinkat, AT_FDCWD, a, AT_REMOVEDIR, 0, 0);
        case SYS_rename: return raw(SYS_renameat, AT_FDCWD, a, AT_FDCWD, b, 0);
        case SYS_chmod: return raw(SYS_fchmodat, AT_FDCWD, a, b, 0, 0);
        case SYS_pipe: return raw(SYS_pipe2, a, 0, 0, 0, 0);
        case SYS_dup2: return raw(SYS_dup3, a, b, 0, 0, 0);
        case SYS_epoll_create: return raw(SYS_epoll_create1, 0, 0, 0, 0, 0);
        case SYS_epoll_wait: return raw(SYS_epoll_pwait, a, b, c, d, 0);
        case SYS_poll: {
            struct timespec limit = {(int)c / 1000, ((int)c % 1000) * 1000000L};
            return raw(SYS_ppoll, a, b, (int)c < 0 ? 0 : (long)&limit, 0, 0);
        }
        case SYS_accept: return raw(SYS_accept4, a, b, c, 0, 0);
        case SYS_eventfd: return raw(SYS_eventfd2, a, 0, 0, 0, 0);
        default: return -ENOSYS;
    }
}
#endif

static void on_sigsys(int sig, siginfo_t *info, void *context) {
    (void)sig;
    ucontext_t *uc = context;
    log_blocked(info->si_syscall);
#if defined(__aarch64__)
    uc->uc_mcontext.regs[0] = (unsigned long)-ENOSYS;
#elif defined(__x86_64__)
    greg_t *r = uc->uc_mcontext.gregs;
    r[REG_RAX] = translate(info->si_syscall, r[REG_RDI], r[REG_RSI], r[REG_RDX], r[REG_R10]);
#endif
}

__attribute__((constructor)) static void start(void) {
    struct sigaction action = {0};
    action.sa_sigaction = on_sigsys;
    action.sa_flags = SA_SIGINFO | SA_NODEFER;
    NEXT(sigaction)(SIGSYS, &action, NULL);
}

int accept(int fd, struct sockaddr *address, socklen_t *length) { return accept4(fd, address, length, 0); }

// O programa não pode trocar nem bloquear o tratador acima.
int sigaction(int sig, const struct sigaction *action, struct sigaction *old) {
    return NEXT(sigaction)(sig, sig == SIGSYS ? NULL : action, old);
}
sighandler_t signal(int sig, sighandler_t handler) {
    return sig == SIGSYS ? SIG_DFL : NEXT(signal)(sig, handler);
}
static const sigset_t *without_sigsys(const sigset_t *set, sigset_t *copy) {
    if (!set) return NULL;
    *copy = *set;
    sigdelset(copy, SIGSYS);
    return copy;
}
int pthread_sigmask(int how, const sigset_t *set, sigset_t *old) {
    sigset_t copy;
    return NEXT(pthread_sigmask)(how, how == SIG_UNBLOCK ? set : without_sigsys(set, &copy), old);
}
int sigprocmask(int how, const sigset_t *set, sigset_t *old) {
    sigset_t copy;
    return NEXT(sigprocmask)(how, how == SIG_UNBLOCK ? set : without_sigsys(set, &copy), old);
}

// ---- Rede: o Android não tem /etc/resolv.conf nem deixa listar interfaces; o app responde ----

int connect_abstract(const char *env_name) {
    const char *name = getenv(env_name);
    if (!name || strlen(name) > 100) return -1;
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return -1;
    struct sockaddr_un address = {.sun_family = AF_UNIX};
    memcpy(address.sun_path + 1, name, strlen(name));
    if (connect(fd, (struct sockaddr *)&address, offsetof(struct sockaddr_un, sun_path) + 1 + strlen(name)) != 0) {
        close(fd);
        return -1;
    }
    return fd;
}

/** Envia uma linha e devolve a resposta inteira, ou NULL. */
static char *ask(const char *kind, const char *argument) {
    int fd = connect_abstract(ENV_NET_SOCKET);
    if (fd < 0) return NULL;
    char line[600];
    int length = snprintf(line, sizeof line, "%s %s\n", kind, argument);
    char *reply = NULL;
    if (length < (int)sizeof line && send(fd, line, length, MSG_NOSIGNAL) == length) {
        size_t used = 0, size = 16384;
        reply = malloc(size);
        ssize_t n;
        while (reply && used < size - 1 && (n = read(fd, reply + used, size - 1 - used)) > 0) used += n;
        if (reply) reply[used] = 0;
    }
    close(fd);
    return reply;
}

int getaddrinfo(const char *node, const char *service, const struct addrinfo *hints, struct addrinfo **result) {
    unsigned char scratch[16];
    if (!node || inet_pton(AF_INET, node, scratch) == 1 || strchr(node, ':') ||
        (hints && (hints->ai_flags & AI_NUMERICHOST))) {
        return NEXT(getaddrinfo)(node, service, hints, result);
    }
    char *reply = ask("R", node);
    if (!reply) return EAI_AGAIN;
    struct addrinfo wanted = hints ? *hints : (struct addrinfo){0};
    wanted.ai_flags = (wanted.ai_flags & ~(AI_CANONNAME | AI_ADDRCONFIG)) | AI_NUMERICHOST;
    struct addrinfo *first = NULL, **tail = &first;
    char *save = NULL;
    for (char *address = strtok_r(reply, "\n", &save); address; address = strtok_r(NULL, "\n", &save)) {
        struct addrinfo *found = NULL;
        if (NEXT(getaddrinfo)(address, service, &wanted, &found) != 0) continue;
        *tail = found;
        while (*tail) tail = &(*tail)->ai_next;
    }
    free(reply);
    if (!first) return EAI_NONAME;
    *result = first;
    return 0;
}

struct node { struct ifaddrs entry; char name[IFNAMSIZ]; struct sockaddr_storage address, mask, broadcast; };

int getifaddrs(struct ifaddrs **result) {
    char *reply = ask("I", "-");
    if (!reply) { errno = EACCES; return -1; }
    struct ifaddrs *first = NULL, **tail = &first;
    char *save = NULL;
    for (char *line = strtok_r(reply, "\n", &save); line; line = strtok_r(NULL, "\n", &save)) {
        char name[IFNAMSIZ], text[INET6_ADDRSTRLEN];
        unsigned index, flags, prefix;
        if (sscanf(line, "%15s %u %u %u %45s", name, &index, &flags, &prefix, text) != 5) continue;
        struct node *n = calloc(1, sizeof *n);
        if (!n) break;
        strcpy(n->name, name);
        n->entry.ifa_name = n->name;
        n->entry.ifa_flags = flags;
        n->entry.ifa_addr = (struct sockaddr *)&n->address;
        n->entry.ifa_netmask = (struct sockaddr *)&n->mask;
        unsigned char *mask;
        if (strchr(text, ':')) {
            struct sockaddr_in6 *a = (void *)&n->address, *m = (void *)&n->mask;
            a->sin6_family = m->sin6_family = AF_INET6;
            inet_pton(AF_INET6, text, &a->sin6_addr);
            if (IN6_IS_ADDR_LINKLOCAL(&a->sin6_addr)) a->sin6_scope_id = index;
            mask = m->sin6_addr.s6_addr;
        } else {
            struct sockaddr_in *a = (void *)&n->address, *m = (void *)&n->mask, *b = (void *)&n->broadcast;
            a->sin_family = m->sin_family = b->sin_family = AF_INET;
            inet_pton(AF_INET, text, &a->sin_addr);
            mask = (unsigned char *)&m->sin_addr;
            if (flags & IFF_BROADCAST) n->entry.ifa_broadaddr = (struct sockaddr *)&n->broadcast;
        }
        unsigned limit = strchr(text, ':') ? 128 : 32;
        for (unsigned bit = 0; bit < prefix && bit < limit; bit++) mask[bit / 8] |= 0x80 >> (bit % 8);
        if (limit == 32) {
            struct sockaddr_in *a = (void *)&n->address, *m = (void *)&n->mask, *b = (void *)&n->broadcast;
            b->sin_addr.s_addr = a->sin_addr.s_addr | ~m->sin_addr.s_addr;
        }
        *tail = &n->entry;
        tail = &n->entry.ifa_next;
    }
    free(reply);
    *result = first;
    return 0;
}

void freeifaddrs(struct ifaddrs *list) {
    while (list) {
        struct ifaddrs *next = list->ifa_next;
        free(list);
        list = next;
    }
}

unsigned if_nametoindex(const char *name) {
    unsigned found = 0;
    char *reply = ask("I", "-"), *save = NULL;
    if (!reply) return 0;
    for (char *line = strtok_r(reply, "\n", &save); line && !found; line = strtok_r(NULL, "\n", &save)) {
        char current[IFNAMSIZ];
        unsigned index;
        if (sscanf(line, "%15s %u", current, &index) == 2 && !strcmp(current, name)) found = index;
    }
    free(reply);
    if (!found) errno = ENODEV;
    return found;
}

char *if_indextoname(unsigned index, char *name) {
    char *result = NULL, *reply = ask("I", "-"), *save = NULL;
    if (reply) for (char *line = strtok_r(reply, "\n", &save); line && !result; line = strtok_r(NULL, "\n", &save)) {
        char current[IFNAMSIZ];
        unsigned value;
        if (sscanf(line, "%15s %u", current, &value) == 2 && value == index) result = strcpy(name, current);
    }
    free(reply);
    if (!result) errno = ENXIO;
    return result;
}
