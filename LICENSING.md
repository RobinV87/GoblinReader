# Licensing

The original GoblinReader source code for which Robin Versloot holds copyright is offered under the GNU General Public License, version 3 only (SPDX: `GPL-3.0-only`). See [LICENSE](LICENSE). This does not relicense third-party software, assets, fonts, dictionaries, or user publications; their respective terms and required notices continue to apply.

## Distribution review required

The current Android build includes third-party libraries that need a compatibility review before the GPL-licensed source and a combined APK can be distributed together:

- [Junrar 7.5.5](https://github.com/junrar/junrar/blob/v7.5.5/LICENSE) uses the UnRAR license, which restricts the use of its compression-related code.
- [Google ML Kit Translation](https://developers.google.com/ml-kit/terms) version 17.0.3 is subject to Google's terms, including restrictions on source extraction and reverse engineering; the SDK also sends usage and performance metrics. Additional [translation-specific terms](https://developers.google.com/ml-kit/language/translation/translation-terms) apply.
- [Readium Kotlin Toolkit 3.1.2](https://github.com/readium/kotlin-toolkit/blob/3.1.2/LICENSE) uses BSD-3-Clause; [SMBJ](https://github.com/hierynomus/smbj) uses Apache-2.0. Their notices must be retained.

No special GPL linking exception is granted here. This source-code licensing notice does not certify that existing APKs are GPL-compliant. Resolve the restricted dependencies and verify complete transitive licenses, asset rights, notices and corresponding source obligations before distributing a new combined GPL-licensed APK. This document does not establish a license for any third-party code or previously distributed binaries.

