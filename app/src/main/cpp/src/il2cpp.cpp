
// ================================================================================
// [TG] @imguisource_bot -> @ImGui_Source_FIXNEY (ImGui Source) -> @il2cpp_src (shit src 🧨)
// ================================================================================

#include "il2cpp.hpp"

#include <dlfcn.h>
#include <link.h>
#include <cstring>

namespace cg {

uintptr_t g_base = 0;

static int find_libil2cpp(struct dl_phdr_info* info, size_t, void*) {
    if (info->dlpi_name && std::strstr(info->dlpi_name, "libil2cpp.so")) {
        g_base = (uintptr_t)info->dlpi_addr;
        return 1;
    }
    return 0;
}

bool init_il2cpp() {
    if (g_base) return true;
    dl_iterate_phdr(find_libil2cpp, nullptr);
    return g_base != 0;
}

void init_metadata(void* cell) {
    if (cell) F<void (*)(void*)>(FN_InitMetadata)(cell);
}

void init_class(void* klass) {
    if (klass) F<void (*)(void*)>(FN_InitClass)(klass);
}

void* get_static_fields(uint32_t slot_rva) {
    if (g_base < 0x10000) return nullptr;
    void* cell = *(void**)(g_base + slot_rva);
    if (!cell || ((uintptr_t)cell & 7)) return nullptr;
    init_metadata(cell);
    void* klass = *(void**)cell;
    if (!klass || ((uintptr_t)klass & 7)) return nullptr;
    if (rd<uint32_t>((char*)klass + 0xE4) == 0) init_class(klass);
    return *(void**)((char*)klass + 0xB8);
}

void* get_object(uint32_t slot_rva) {
    void* st = get_static_fields(slot_rva);
    return st ? *(void**)st : nullptr;
}

std::string read_string(void* s) {
    if (!s) return {};
    int len = rd<int>((char*)s + STR_length);
    if (len <= 0 || len > 256) return {};
    const uint16_t* p = (const uint16_t*)((char*)s + STR_chars);
    std::string out;
    out.reserve((size_t)len);
    for (int i = 0; i < len; i++) {
        uint32_t c = p[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < len) {
            uint32_t d = p[i + 1];
            if (d >= 0xDC00 && d <= 0xDFFF) {
                c = 0x10000 + ((c - 0xD800) << 10) + (d - 0xDC00);
                i++;
            }
        }
        if (c < 0x80) {
            out.push_back((char)c);
        } else if (c < 0x800) {
            out.push_back((char)(0xC0 | (c >> 6)));
            out.push_back((char)(0x80 | (c & 0x3F)));
        } else if (c < 0x10000) {
            out.push_back((char)(0xE0 | (c >> 12)));
            out.push_back((char)(0x80 | ((c >> 6) & 0x3F)));
            out.push_back((char)(0x80 | (c & 0x3F)));
        } else {
            out.push_back((char)(0xF0 | (c >> 18)));
            out.push_back((char)(0x80 | ((c >> 12) & 0x3F)));
            out.push_back((char)(0x80 | ((c >> 6) & 0x3F)));
            out.push_back((char)(0x80 | (c & 0x3F)));
        }
    }
    return out;
}

std::string object_class_name(void* obj) {
    if (!obj) return {};
    void* klass = *(void**)obj;
    if (!klass) return {};
    const char* n = rd<const char*>((char*)klass + 0x10);
    if (!n) return {};
    std::string s;
    for (int i = 0; i < 96 && n[i]; i++) s.push_back(n[i]);
    return s;
}

int list_size(void* list) {
    return list ? rd<int>((char*)list + LIST_size) : 0;
}

int array_len(void* arr) {
    return arr ? rd<int>((char*)arr + ARRAY_max_length) : 0;
}

void* array_get(void* arr, int index) {
    if (!arr || index < 0) return nullptr;
    int len = rd<int>((char*)arr + ARRAY_max_length);
    if (index >= len) return nullptr;
    return *(void**)((uintptr_t)arr + ARRAY_items + (size_t)index * 8);
}

void* list_get(void* list, int index) {
    if (!list || index < 0) return nullptr;
    int size = rd<int>((char*)list + LIST_size);
    if (index >= size) return nullptr;
    return array_get(rdp(list, LIST_items), index);
}

} // namespace cg
