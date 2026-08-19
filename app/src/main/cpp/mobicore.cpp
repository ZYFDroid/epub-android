#include <jni.h>
#include <android/log.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

#include "mobi_epub_writer.h"
#include "libmobi/src/mobi.h"

#define LOG_TAG "MobiCore"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

static std::string jstring_to_string(JNIEnv *env, jstring js) {
    if (js == NULL) {
        return std::string();
    }
    const char *chars = env->GetStringUTFChars(js, NULL);
    if (chars == NULL) {
        return std::string();
    }
    std::string out(chars);
    env->ReleaseStringUTFChars(js, chars);
    return out;
}

static std::string json_escape(const char *s) {
    std::string out;
    if (s == NULL) {
        return out;
    }
    const unsigned char *p = reinterpret_cast<const unsigned char *>(s);
    while (*p) {
        unsigned char c = *p++;
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

/* Extract the embedded cover record to out_path. Returns 0 on success,
 * -1 when no cover is present, or a MOBI_RET error code. */
static int extract_cover(const MOBIData *m, const char *out_path) {
    if (m == NULL || out_path == NULL) {
        return MOBI_PARAM_ERR;
    }
    MOBIPdbRecord *record = NULL;
    MOBIExthHeader *exth = mobi_get_exthrecord_by_tag(m, EXTH_COVEROFFSET);
    if (exth != NULL) {
        uint32_t offset = mobi_decode_exthvalue(static_cast<const unsigned char *>(exth->data), exth->size);
        size_t first_resource = mobi_get_first_resource_record(m);
        record = mobi_get_record_by_seqnumber(m, first_resource + offset);
    }
    if (record == NULL || record->size < 4) {
        return -1;
    }

    FILE *fp = fopen(out_path, "wb");
    if (fp == NULL) {
        return MOBI_WRITE_FAILED;
    }
    size_t written = fwrite(record->data, 1, record->size, fp);
    fclose(fp);
    if (written != record->size) {
        remove(out_path);
        return MOBI_WRITE_FAILED;
    }
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zyfdroid_epub_utils_Azw3Converter_nativeConvertToEpub(
        JNIEnv *env, jclass, jstring jSrc, jstring jDst) {
    std::string src = jstring_to_string(env, jSrc);
    std::string dst = jstring_to_string(env, jDst);
    if (src.empty() || dst.empty()) {
        return MOBI_PARAM_ERR;
    }

    MOBIData *m = mobi_init();
    if (m == NULL) {
        return MOBI_MALLOC_FAILED;
    }
    MOBI_RET ret = mobi_load_filename(m, src.c_str());
    if (ret != MOBI_SUCCESS) {
        mobi_free(m);
        return ret;
    }
    if (mobi_is_replica(m)) {
        mobi_free(m);
        return MOBI_FILE_UNSUPPORTED;
    }
    if (m->rh != NULL && m->rh->encryption_type == MOBI_ENCRYPTION_V2) {
        mobi_free(m);
        return MOBI_FILE_ENCRYPTED;
    }

    MOBIRawml *rawml = mobi_init_rawml(m);
    if (rawml == NULL) {
        mobi_free(m);
        return MOBI_MALLOC_FAILED;
    }
    ret = mobi_parse_rawml(rawml, m);
    if (ret != MOBI_SUCCESS) {
        mobi_free_rawml(rawml);
        mobi_free(m);
        return ret;
    }

    int result = write_epub(rawml, dst.c_str());
    mobi_free_rawml(rawml);
    mobi_free(m);
    if (result != MOBI_SUCCESS) {
        remove(dst.c_str());
    }
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_zyfdroid_epub_utils_Azw3Converter_nativeGetBookInfo(
        JNIEnv *env, jclass, jstring jSrc, jstring jCoverOut) {
    std::string src = jstring_to_string(env, jSrc);
    std::string cover_out = jstring_to_string(env, jCoverOut);
    if (src.empty()) {
        return env->NewStringUTF("{\"error\":2}");
    }

    MOBIData *m = mobi_init();
    if (m == NULL) {
        return env->NewStringUTF("{\"error\":7}");
    }
    MOBI_RET ret = mobi_load_filename(m, src.c_str());
    if (ret != MOBI_SUCCESS) {
        mobi_free(m);
        char buf[64];
        snprintf(buf, sizeof(buf), "{\"error\":%d}", ret);
        return env->NewStringUTF(buf);
    }

    char *title = mobi_meta_get_title(m);
    char *author = mobi_meta_get_author(m);
    int encrypted = (m->rh != NULL && m->rh->encryption_type == MOBI_ENCRYPTION_V2) ? 1 : 0;

    std::string cover_json = "\"cover\":\"\"";
    if (!cover_out.empty()) {
        int cover_ret = extract_cover(m, cover_out.c_str());
        if (cover_ret == 0) {
            cover_json = "\"cover\":\"" + json_escape(cover_out.c_str()) + "\"";
        } else if (cover_ret > 0) {
            LOGD("Cover extraction failed with code %d", cover_ret);
        }
    }

    std::string json = "{\"title\":\"" + json_escape(title) + "\",\"author\":\""
            + json_escape(author) + "\"," + cover_json + ",\"error\":0,\"encrypted\":"
            + std::to_string(encrypted) + "}";

    free(title);
    free(author);
    mobi_free(m);
    return env->NewStringUTF(json.c_str());
}
