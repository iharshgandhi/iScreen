#include <assert.h>
#include <stdbool.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <plist/plist.h>
#include "http_request.h"

#define MAX_AIRPLAY_VIDEO 2
#define logger_log(...) ((void)0)
typedef struct { int updates; } airplay_video_t;
typedef struct {
    int current_video;
    airplay_video_t *airplay_video[MAX_AIRPLAY_VIDEO];
    struct { void *cls; void (*on_video_stop)(void *); } callbacks;
} raop_t;
typedef struct { raop_t *raop; } raop_conn_t;
typedef struct { bool empty; } http_response_t;
static void http_response_add_header(http_response_t *r, const char *key, const char *v) {
    if (!strcmp(key, "Content-Length") && !strcmp(v, "0")) r->empty = true;
}
static void set_language_code(airplay_video_t *v, const char *s, size_t n) {
    assert(n == 2 && !strcmp(s, "en"));
    v->updates++;
}
static void set_language_name(airplay_video_t *v, const char *s, size_t n) {
    assert(n == 7 && !strcmp(s, "English"));
    v->updates++;
}
#include "property.inc"

static void send_property(raop_t *r, const char *key, const char *data, int size, bool empty) {
    char header[320];
    int len = snprintf(header, sizeof(header),
        "PUT /setProperty?%s HTTP/1.1\r\nHost: receiver\r\nContent-Type: application/x-apple-binary-plist\r\nContent-Length: %d\r\n\r\n", key, size);
    http_request_t *req = http_request_init();
    http_request_add_data(req, header, len);
    if (size) http_request_add_data(req, data, size);
    assert(http_request_is_complete(req));
    raop_conn_t conn = {r};
    http_response_t response = {0};
    char *body = NULL;
    int n = 0;
    http_handler_set_property(&conn, req, &response, &body, &n);
    assert(response.empty == empty);
    if (!strcmp(key, "actionAtItemEnd")) {
        assert(body && n > 0);
        plist_t result = NULL;
        plist_from_xml(body, n, &result);
        assert(result);
        uint64_t error = 1;
        plist_get_uint_val(plist_dict_get_item(result, "errorCode"), &error);
        assert(error == 0);
        plist_free(result);
    }
    if (body) plist_mem_free(body);
    http_request_destroy(req);
}
static void on_stop(void *cls) {
    ++*(int *)cls;
}

int main(void) {
    int stops = 0;
    raop_t r = {.current_video = -1, .callbacks = {&stops, on_stop}};
    raop_conn_t conn = {&r};
    airplay_video_t video = {0};
    send_property(&r, "actionAtItemEnd", NULL, 0, false);
    plist_t root = plist_new_dict(), options = plist_new_array(), option = plist_new_dict();
    plist_array_append_item(options, plist_new_dict());
    plist_dict_set_item(option, "MediaSelectionOptionsName", plist_new_string("English"));
    plist_dict_set_item(option, "MediaSelectionOptionsUnicodeLanguageIdentifier", plist_new_string("en"));
    plist_array_append_item(options, option);
    plist_dict_set_item(root, "value", options);
    char *bin = NULL;
    uint32_t length = 0;
    plist_to_bin(root, &bin, &length);
    plist_free(root);
    r.current_video = MAX_AIRPLAY_VIDEO;
    send_property(&r, "selectedMediaArray", bin, length, true);
    r.current_video = -1;
    for (int i = 0; i < 100; ++i) {
        send_property(&r, "selectedMediaArray", bin, length, true);
        r.current_video = 0;
        send_property(&r, "selectedMediaArray", bin, length, true);
        r.airplay_video[0] = &video;
        send_property(&r, "selectedMediaArray", "bplist00", 8, true);
        send_property(&r, "selectedMediaArray", bin, length, false);
        http_handler_stop(&conn, NULL, NULL, NULL, NULL);
        assert(stops == i + 1 && r.current_video == -1);
        assert(r.airplay_video[0] == &video);
        send_property(&r, "selectedMediaArray", bin, length, true);
        assert(video.updates == (i + 1) * 2);
        r.airplay_video[0] = NULL;
        send_property(&r, "actionAtItemEnd", NULL, 0, false);
    }
    assert(video.updates == 200);
    plist_mem_free(bin);
    puts("OK: direct controls and 100 playlist start/stop/retry cycles");
}
