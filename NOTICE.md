# Attribution & Legal Notices

**Dial** — Copyright (C) 2026 shteeeb (<https://github.com/shteeeb/Dial>)  
Licensed under the **GNU General Public License v3.0** (see [LICENSE](LICENSE)).

This project is based on [BitChord](https://github.com/kushagrasinghx/BitChord) and incorporates components from upstream open-source projects credited in [README.md](README.md) and in-file license headers.

---

## Additional Terms under GPL-3.0 Section 7

In accordance with Section 7 of the GNU General Public License v3.0, the following additional terms apply to original contributions made to Dial:

1. **Preservation of Attribution (Section 7(b)):**
   Any distribution, fork, or derivative work incorporating Dial's code must preserve all existing copyright notices, this `NOTICE.md` file, and the author attribution in both the source repository (e.g., README / credits) and the application's Appropriate Legal Notices UI (such as the Settings / About footer):
   > "Includes code from Dial (https://github.com/shteeeb/Dial) by shteeeb, licensed under GPL-3.0."

2. **Marking of Modifications (Sections 5(a) & 7(c)):**
   Modified versions must carry prominent notices stating that you modified the work (with relevant dates) and must not misrepresent the modified version as the original Dial.

3. **Name & Branding (Section 7(e)):**
   The GPL-3.0 license does not grant permission to use the name **"Dial"** or its app icons/branding to identify a fork or derivative application without prior written permission. Forks must use a distinct app name and icon while keeping the attribution notices above intact.

---

## Third-party data: SponsorBlock

Dial's SponsorBlock feature (Settings › SponsorBlock, off by default) uses SponsorBlock data licensed under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/) from https://sponsor.ajay.app/ (project: https://github.com/ajayyy/SponsorBlock). Dial is a read-only client written for Dial: it asks for skip segments by a short hash prefix of the video ID, keeps the answers on the device for a week, and never submits segments, votes or sends a user ID. No code from the SponsorBlock project is included.

---

## Third-party fonts

The "Pixel" font setting uses these fonts. Characters that a pixel font does not have come from the normal font.

- **Tiny5 LCD**, Copyright 2022-2025 The Tiny5 Project Authors (<https://github.com/Gissio/font_Tiny5>), for the logo's "DIAL" and the Dial font's headers. The headers use a modified copy whose small letters show the capitals (`scripts/make-caps-font.py`); the logo uses the unmodified file. Licensed under the [SIL Open Font License, Version 1.1](https://openfontlicense.org); the license text is also in the font file.
- **Pixelbasel**, Copyright (c) 2025 GGBotNet (<https://ggbot.net>), with Reserved Font Name "Pixelbasel". Licensed under the [SIL Open Font License, Version 1.1](https://openfontlicense.org). Dial ships the file unmodified, with its license in `assets/licenses/Pixelbasel-OFL.txt`.
- **Square Dot-Matrix** by Onur Cem TAN (Krafti Lab), for headers. The font file states no license.
  TODO: get the license terms from the maker before a release.
- **Dogica Pixel**, Copyright (c) 2020, Roberto Mocci (<patreon.com/rmocci | da.iosonor@gmail.com >), with Reserved Font Name Dogica Pixel. Licensed under the [SIL Open Font License, Version 1.1](https://openfontlicense.org); the license text is also in the font file. Dial ships a **modified copy**, drawn at 3/4 size with taller lines and renamed "Dial Dot 8x8", because the license reserves the original name.
- **Silkscreen** (regular and bold) by Jason Kottke (<https://kottke.org/plus/type/silkscreen/>). Free for personal and corporate use; it may be redistributed in unmodified form. Dial ships the files unmodified.
- **Pixel Arial 11** (regular and bold), by "Max Remix", a pixel rendering of Arial at 11 px. Its note says "use this font however you feel". Dial ships a copy whose character map holds ASCII only, because the entries above ASCII are empty or point at the wrong shapes; the normal font draws those characters. The design is from Arial, whose rights holders did not give a license here.

---

## No Warranty

Dial is distributed in the hope that it will be useful, but **WITHOUT ANY WARRANTY**; without even the implied warranty of **MERCHANTABILITY** or **FITNESS FOR A PARTICULAR PURPOSE**. See [LICENSE](LICENSE) for full details.
