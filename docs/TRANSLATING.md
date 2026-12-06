# Translating Shelter Plus

Shelter Plus speaks many languages. The texts it took over from the original Shelter were translated by people. The texts Shelter Plus added are in English and twelve other languages, and those twelve were made with help from machines, so they can sound stiff or be plainly wrong. A native speaker can fix that in minutes, and every fix helps everyone who uses the app in that language.

The twelve languages kept complete are Arabic (`ar`), Bengali (`bn`), Spanish (`es`), Hindi (`hi`), Indonesian (`in`, the code Android uses for it; a folder called `values-id` is never shown), Brazilian Portuguese (`pt-rBR`), Russian (`ru-rRU`), Turkish (`tr`), Ukrainian (`uk`), Urdu (`ur`), Simplified Chinese (`zh-rCN`) and Traditional Chinese (`zh-rTW`).

## How to help today

1. Find your language's folder in the source code: `app/src/main/res/values-XX/`, where `XX` is your language code, for example `values-ru-rRU`, `values-fa`, `values-zh-rCN`. The English originals are in `app/src/main/res/values/`: `strings.xml` (the original Shelter's texts and some of Shelter Plus's) and the `strings_*.xml` files (Shelter Plus's, one file per part of the app). A translation goes into the file with the same name in your language's folder; create the file if it is not there yet.
2. Correct what reads badly, or add the texts that are missing (anything missing is shown in English). To list what a language still lacks, run this from the top folder: `python -I tools/missing_strings.py XX` (for example `ru-rRU`).
3. Check each file you changed: `python -I tools/check_strings.py app/src/main/res/values/strings_plus.xml app/src/main/res/values-XX/strings_plus.xml`. It finds broken XML, placeholders that differ and apostrophes or quotes that are not escaped.
4. Send the change as a pull request on GitHub, or open an issue with the corrected lines if you do not use git.

Things to keep as they are:

- Placeholders such as `%1$s`, `%2$d` and `%d`: keep each one, in any order your language needs.
- `\'` and `\"` inside texts (an escaped apostrophe and quote), and `\n` (a line break).
- Names of Android screens: use the words your phone shows in that language.
- `translatable="false"` texts: leave them out.
- A comment such as `<!-- max 40 -->` above an English text says how many characters fit on the screen. Try to stay within it.

## New languages

Languages whose speakers would gain most: Persian (`values-fa`) and Vietnamese (`values-vi`) have only the original Shelter's texts so far; Dari, Burmese, Filipino, Uzbek, Tajik, Kazakh and Kyrgyz have none yet. Open an issue to say you are working on one, so that two people do not do the same work.

## Weblate

The plan is to move translations to a free hosted Weblate for open-source projects ([Hosted Weblate](https://hosted.weblate.org/hosting/) or [Codeberg Translate](https://translate.codeberg.org/)), so that you can translate in the browser without git. Until that project exists, use the steps above; this page will link to it once it is set up.

## Style

Shelter Plus writes plainly: short sentences, everyday words, the way you would explain something to a friend. Prefer that over the formal wording of Android's own settings where your language allows it.
