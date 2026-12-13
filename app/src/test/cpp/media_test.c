#include <assert.h>
#include <stdbool.h>
#include <stdio.h>
#include <plist/plist.h>
#include "http_request.h"
#include "iscreen_text_play.h"

int main(void) {
    const char photo[] = "PUT /photo HTTP/1.1\r\nhost: receiver\r\nx-apple-assetaction: cacheOnly\r\nContent-Length: 3\r\n\r\nabc";
    http_request_t *req = http_request_init();
    http_request_add_data(req, photo, sizeof(photo) - 2);
    assert(!http_request_is_complete(req));
    http_request_add_data(req, photo + sizeof(photo) - 2, 1);
    assert(http_request_is_complete(req));
    assert(!strcmp(http_request_get_header(req, "Host"), "receiver"));
    assert(!strcmp(http_request_get_header(req, "X-Apple-AssetAction"), "cacheOnly"));
    assert(iscreen_media_control(http_request_get_url(req)));
    assert(iscreen_media_control("/play"));
    assert(iscreen_media_control("/playback-info"));
    assert(iscreen_media_control("/stop"));
    assert(!iscreen_media_control("/master.m3u8"));
    http_request_destroy(req);

    const char play[] = "content-location: http://192.168.1.2:9000/clip.mov\r\nStart-Position-Seconds: 3.5\r\n";
    plist_t dict = iscreen_text_play(play, sizeof(play) - 1);
    char *url = NULL;
    double pos = 0;
    plist_get_string_val(plist_dict_get_item(dict, "Content-Location"), &url);
    plist_get_real_val(plist_dict_get_item(dict, "Start-Position-Seconds"), &pos);
    assert(url && !strcmp(url, "http://192.168.1.2:9000/clip.mov") && pos == 3.5);
    plist_mem_free(url);
    plist_free(dict);
    assert(!iscreen_text_play(play, sizeof(play)));
    assert(!iscreen_text_play(play, 0));
    puts("OK: split photo, case-insensitive headers, direct controls, playlist routing, text play");
}
