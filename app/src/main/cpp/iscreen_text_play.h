/* Legacy POST /play uses a length-delimited text/parameters body. */
#include <strings.h>
#include <string.h>
#include <stdlib.h>

static int iscreen_media_control(const char *url) {
    return !strcmp(url, "/photo") || !strcmp(url, "/play") ||
        !strcmp(url, "/stop") || !strcmp(url, "/server-info") ||
        !strcmp(url, "/playback-info") || !strncmp(url, "/rate?", 6) ||
        !strncmp(url, "/scrub?", 7);
}

static plist_t iscreen_text_play(const char *body, int size) {
    if (size < 1 || size > 16384 || memchr(body, 0, size)) return NULL;
    char *copy = strndup(body, size);
    if (!copy) return NULL;
    plist_t dict = plist_new_dict();
    char *save = NULL;
    for (char *line = strtok_r(copy, "\r\n", &save); line; line = strtok_r(NULL, "\r\n", &save)) {
        char *value = strchr(line, ':');
        if (!value) continue;
        *value++ = 0;
        value += strspn(value, " \t");
        if (!strcasecmp(line, "Content-Location")) {
            plist_dict_set_item(dict, "Content-Location", plist_new_string(value));
        } else if (!strcasecmp(line, "Start-Position-Seconds")) {
            plist_dict_set_item(dict, "Start-Position-Seconds", plist_new_real(strtod(value, NULL)));
        }
    }
    free(copy);
    return dict;
}
