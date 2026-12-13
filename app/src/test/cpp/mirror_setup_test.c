#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <sys/socket.h>

static int starts, joins, closes, initializations;
typedef struct {
    int running, joined, mirror_data_sock;
    uint64_t setup_id;
    uint8_t show_client_FPS_data;
    unsigned short mirror_data_lport;
    struct sockaddr_storage remote_saddr;
    struct { void *cls; void (*mirror_video_running)(void *, bool); } callbacks;
} raop_rtp_mirror_t;
#define MUTEX_LOCK(x) ((void)0)
#define MUTEX_UNLOCK(x) ((void)0)
#define THREAD_CREATE(...) (++starts)
#define THREAD_JOIN(x) (++joins)
#define CLOSESOCKET(x) (++closes)
#define logger_log(...) ((void)0)
#define MIRROR_EVENT(x) ((void)0)
#define mirror_buffer_init_aes(...) (++initializations)
static int raop_rtp_mirror_init_socket(raop_rtp_mirror_t *m, int ipv6) {
    m->mirror_data_sock = 7;
    m->mirror_data_lport = 42000 + starts;
    return 0;
}
void raop_rtp_mirror_stop(raop_rtp_mirror_t *);
#include "setup.inc"

int main(void) {
    raop_rtp_mirror_t m = {.joined = 1};
    uint64_t id = 1;
    unsigned short port = 0;
    raop_rtp_mirror_init_aes(&m, &id);
    raop_rtp_mirror_start(&m, &port, 0);
    assert(port == 42000);
    port = 0;
    raop_rtp_mirror_init_aes(&m, &id);
    raop_rtp_mirror_start(&m, &port, 0);
    assert(port == 42000 && starts == 1 && initializations == 1 && joins == 0);
    id++;
    raop_rtp_mirror_init_aes(&m, &id);
    raop_rtp_mirror_start(&m, &port, 0);
    assert(port == 42001 && starts == 2 && joins == 1 && closes == 1);
    m.running = 0; // reader already exited
    raop_rtp_mirror_stop(&m);
    raop_rtp_mirror_stop(&m);
    assert(joins == 2 && closes == 2);
    puts("OK: repeated SETUP, replacement stream and reader cleanup");
}
