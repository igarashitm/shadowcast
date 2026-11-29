# Dictionary fixture packs

Tiny dictionary packs for the JVM tests of the dictionary lookup (#50), built with the dictpack
repository's build script (`scripts/build.py`) from the full sources and `--only` with the word
lists in this folder:

- `en-en.sqlite`: English Wiktionary, English entries, via wiktextract (kaikki.org extract of
  2026-10-30), entries for `en-words.txt` and the forms leading to them.
- `ja-ja.sqlite`: Japanese Wiktionary, Japanese entries, via wiktextract (kaikki.org extract of
  2026-11-02), for `ja-words.txt`.
- `ja-en.sqlite`: JMdict (`JMdict_e`, 2026-11-28), for `ja-words.txt`.

Licences and attribution:

- The Wiktionary text is by Wiktionary's contributors, under the Creative Commons
  Attribution-ShareAlike 4.0 licence (https://creativecommons.org/licenses/by-sa/4.0/) and the GNU
  Free Documentation License. It was converted to SQLite and reduced (definitions, short examples,
  inflected forms).
- This package uses the JMdict/EDICT dictionary files. These files are the property of the
  Electronic Dictionary Research and Development Group, and are used in conformance with the
  Group's licence (https://www.edrdg.org/edrdg/licence.html, CC BY-SA 4.0). See
  https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project. Converted to SQLite and
  reduced (spellings, readings, parts of speech, English glosses).
