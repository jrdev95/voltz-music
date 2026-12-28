// Protocolo entre as bibliotecas da ponte e o app, por sockets locais abstratos.
#pragma once
#include <stdint.h>

#define ENV_AUDIO_SOCKET "PLAYER_AUDIO_SOCKET"
#define ENV_NET_SOCKET "PLAYER_NET_SOCKET"

enum { MSG_FORMAT = 1, MSG_DATA = 2, MSG_PAUSE = 3, MSG_RESUME = 4, MSG_FLUSH = 5, MSG_VOLUME = 6 };

struct msg_header { uint32_t type, length; };

// Resposta do app: total já tocado ou descartado e quanto cabe na saída dele.
struct position_report { int64_t played, capacity; };

int connect_abstract(const char *env_name);
