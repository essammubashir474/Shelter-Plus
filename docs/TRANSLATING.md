# Translating Shelter Plus

Shelter Plus speaks many languages. The texts it took over from the original Shelter were translated by people. The texts Shelter Plus added are in English and twelve other languages, and those twelve were made with help from machines, so they can sound stiff or be plainly wrong. A native speaker can fix that in minutes, and every fix helps everyone who uses the app in that language.

## How to help today

1. Find your language's file in the source code:
   - `app/src/main/res/values-XX/strings.xml` (the original Shelter's texts) and `strings_plus.xml` (Shelter Plus's), where `XX` is your language code, for example `values-ru-rRU`, `values-fa`, `values-zh-rCN`. If your language has no `strings_plus.xml` yet, copy the English one and translate it.
   - The English originals are in `app/src/main/res/values/`.
2. Correct what reads badly, or add the texts that are missing (anything missing is shown in English).
3. Send the change as a pull request on GitHub, or open an issue with the corrected lines if you do not use git.

Things to keep as they are:

- Placeholders such as `%1$s`, `%2$d` and `%d`: keep each one, in any order your language needs.
- `\'` and `\"` inside texts (an escaped apostrophe and quote).
- Names of Android screens: use the words your phone shows in that language.
- `translatable="false"` texts: leave them out.

## New languages

Languages whose speakers would gain most: Persian (`values-fa`) and Vietnamese (`values-vi`) have only the original Shelter's texts so far; Dari, Burmese, Filipino, Uzbek, Tajik, Kazakh and Kyrgyz have none yet. Open an issue to say you are working on one, so that two people do not do the same work.

## Weblate

The plan is to move translations to a free hosted Weblate for open-source projects ([Hosted Weblate](https://hosted.weblate.org/hosting/) or [Codeberg Translate](https://translate.codeberg.org/)), so that you can translate in the browser without git. Until that project exists, use the steps above; this page will link to it once it is set up.

## Style

Shelter Plus writes plainly: short sentences, everyday words, the way you would explain something to a friend. Prefer that over the formal wording of Android's own settings where your language allows it.
