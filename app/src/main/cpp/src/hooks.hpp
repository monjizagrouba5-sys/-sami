#pragma once

#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif

void oxide_hook_init(void);
bool oxide_hook_install(void *target, void *replacement, void **orig_out);
void oxide_hook_remove_all(void);

#ifdef __cplusplus
}
#endif
