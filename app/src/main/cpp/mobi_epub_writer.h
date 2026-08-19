#ifndef MOBI_EPUB_WRITER_H
#define MOBI_EPUB_WRITER_H

#include "libmobi/src/mobi.h"

#ifdef __cplusplus
extern "C" {
#endif

/**
 * @brief Write parsed MOBI/AZW3 rawml parts into a valid EPUB zip archive.
 * @param rawml Parsed rawml structure (must not be NULL)
 * @param epub_path Destination .epub file path
 * @return MOBI_SUCCESS on success, MOBI_PARAM_ERR / MOBI_WRITE_FAILED on failure
 */
int write_epub(const MOBIRawml *rawml, const char *epub_path);

#ifdef __cplusplus
}
#endif

#endif

