# Third-Party Notices

## libmobi

- Project: https://github.com/bfabiszewski/libmobi
- Version: 0.12 (vendored under `app/src/main/cpp/libmobi`)
- Copyright: (c) 2014 Bartek Fabiszewski
- License: LGPL-3.0-or-later (see `app/src/main/cpp/libmobi/COPYING`)

libmobi is used to parse DRM-free MOBI/AZW/AZW3 files and convert them to EPUB.
The library source is kept in this repository so that LGPL obligations are met:
it can be recompiled and replaced, and modifications remain covered by the
license. The JNI bridge in `app/src/main/cpp/mobicore.cpp` is our own wrapper.

To replace or relink the library, rebuild `app/src/main/cpp` with your own
libmobi sources and replace `libmobicore.so` in the APK (or rebuild the APK
from this source tree).

## miniz

- Project: https://github.com/richgel999/miniz
- Version: 1.15 (bundled inside libmobi as `src/miniz.c`)
- Copyright: Rich Geldreich
- License: Public domain / Unlicense (see the header of `src/miniz.c`)

miniz is used only to write the EPUB zip container in
`app/src/main/cpp/mobi_epub_writer.c`.
