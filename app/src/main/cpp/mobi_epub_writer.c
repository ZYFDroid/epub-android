/*
 * EPUB writer for libmobi-parsed AZW3/MOBI documents.
 *
 * This is a small adaptation of the create_epub() function from libmobi's
 * mobitool (LGPL-3.0-or-later, Copyright (c) 2014 Bartek Fabiszewski),
 * modified to write to an explicit destination path instead of deriving the
 * file name from the input path.
 */

#include <stdio.h>
#include <string.h>
#include <stdlib.h>

#include "mobi_epub_writer.h"

/* miniz is bundled with libmobi; enable the archive writer APIs needed here.
 * MINIZ_NO_ZLIB_COMPATIBLE_NAMES is provided by CMake. */
#define MINIZ_HEADER_FILE_ONLY
#include "libmobi/src/miniz.c"

#define EPUB_CONTAINER "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" \
    "<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">\n" \
    "  <rootfiles>\n" \
    "    <rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/>\n" \
    "  </rootfiles>\n" \
    "</container>"
#define EPUB_MIMETYPE "application/epub+zip"

int write_epub(const MOBIRawml *rawml, const char *epub_path) {
    if (rawml == NULL || epub_path == NULL) {
        return MOBI_PARAM_ERR;
    }

    mz_zip_archive zip;
    memset(&zip, 0, sizeof(zip));
    mz_bool mz_ret = mz_zip_writer_init_file(&zip, epub_path, 0);
    if (!mz_ret) {
        return MOBI_WRITE_FAILED;
    }

#define ADD_EPUB_ENTRY(name, data, size, compress) \
    do { \
        mz_ret = mz_zip_writer_add_mem(&zip, (name), (data), (size), \
                                       (compress) ? (mz_uint)MZ_DEFAULT_COMPRESSION : MZ_NO_COMPRESSION); \
        if (!mz_ret) { \
            mz_zip_writer_end(&zip); \
            remove(epub_path); \
            return MOBI_WRITE_FAILED; \
        } \
    } while (0)

    /* mimetype must be the first entry and stored uncompressed. */
    ADD_EPUB_ENTRY("mimetype", EPUB_MIMETYPE, sizeof(EPUB_MIMETYPE) - 1, 0);
    ADD_EPUB_ENTRY("META-INF/container.xml", EPUB_CONTAINER, sizeof(EPUB_CONTAINER) - 1, 1);

    char partname[FILENAME_MAX];
    if (rawml->markup != NULL) {
        MOBIPart *curr = rawml->markup;
        while (curr != NULL) {
            MOBIFileMeta file_meta = mobi_get_filemeta_by_type(curr->type);
            snprintf(partname, sizeof(partname), "OEBPS/part%05zu.%s", curr->uid, file_meta.extension);
            ADD_EPUB_ENTRY(partname, curr->data, curr->size, 1);
            curr = curr->next;
        }
    }
    if (rawml->flow != NULL) {
        MOBIPart *curr = rawml->flow;
        /* skip raw html file */
        curr = curr->next;
        while (curr != NULL) {
            MOBIFileMeta file_meta = mobi_get_filemeta_by_type(curr->type);
            snprintf(partname, sizeof(partname), "OEBPS/flow%05zu.%s", curr->uid, file_meta.extension);
            ADD_EPUB_ENTRY(partname, curr->data, curr->size, 1);
            curr = curr->next;
        }
    }
    if (rawml->resources != NULL) {
        MOBIPart *curr = rawml->resources;
        while (curr != NULL) {
            MOBIFileMeta file_meta = mobi_get_filemeta_by_type(curr->type);
            if (curr->size > 0) {
                if (file_meta.type == T_OPF) {
                    snprintf(partname, sizeof(partname), "OEBPS/content.opf");
                } else {
                    snprintf(partname, sizeof(partname), "OEBPS/resource%05zu.%s", curr->uid, file_meta.extension);
                }
                ADD_EPUB_ENTRY(partname, curr->data, curr->size, 1);
            }
            curr = curr->next;
        }
    }

#undef ADD_EPUB_ENTRY

    mz_ret = mz_zip_writer_finalize_archive(&zip);
    if (!mz_ret) {
        mz_zip_writer_end(&zip);
        remove(epub_path);
        return MOBI_WRITE_FAILED;
    }
    mz_ret = mz_zip_writer_end(&zip);
    if (!mz_ret) {
        remove(epub_path);
        return MOBI_WRITE_FAILED;
    }
    return MOBI_SUCCESS;
}

