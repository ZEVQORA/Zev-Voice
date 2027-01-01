// The recogniser of native/zev-asr. Every text is UTF-8. A text that comes back is given back with zev_free.
#ifndef ZEV_ASR_H
#define ZEV_ASR_H
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
bool zev_warm(const char *dir, const char *lang, int32_t threads);
// 0: this language is not here. `words`: the user's own, one a line. `lang` empty: found out by itself.
int64_t zev_start(const char *dir, const char *lang, const char *words, int32_t threads);
// 16 kHz, one channel.
void zev_push(int64_t id, const int16_t *sound, size_t n);
// "+text", "-cancelled" or "-model".
char *zev_finish(int64_t id);
void zev_cancel(int64_t id);
// Lets go of the memory. The next start reads the files again.
void zev_rest(void);
bool zev_ready(const char *dir, const char *pack);
// Null when the file is in its place, otherwise "wrong file", "no space", "unknown file" or "not downloaded".
char *zev_install(const char *dir, const char *name, const char *got);
void zev_remove(const char *dir, const char *pack);
void zev_free(char *text);
#ifdef __cplusplus
}
#endif
#endif
