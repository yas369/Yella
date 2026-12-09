# SMS Ledger

On-device Android app that builds a spending ledger from bank SMS and shows how much you can still spend today.

- Spec: `sms-ledger-v0-features.md` (kept outside the repo)
- Plan: [`tasks/plan.md`](tasks/plan.md) · Tasks: [`tasks/todo.md`](tasks/todo.md) · Flows: [`docs/flows.md`](docs/flows.md) · Look and feel: [`design.md`](design.md) (the one design rulebook) · Play Store: [`docs/play-policy.md`](docs/play-policy.md)

## Modules

| Module | What |
|---|---|
| `core/` | Pure Kotlin/JVM: parsing, ledger rules, formatting. No Android code. |
| `tools/corpus/` | Developer CLI that runs `core` over locally labeled SMS examples. Never shipped. |
| `app/` | Android app: Room, SMS reading, JobScheduler, Compose UI. |

## Build

Requires the Android SDK (`local.properties` → `sdk.dir`) and a JDK. Gradle 9.8 runs on JDK 17–25; Android Studio's bundled JBR works:

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
```

| Task | Command |
|---|---|
| Core tests | `./gradlew :core:test` |
| App unit tests (both builds) | `./gradlew testOfflineDebugUnitTest testSmsDebugUnitTest` |
| Debug APKs | `./gradlew assembleOfflineDebug assembleSmsDebug` |
| Corpus report | `./gradlew :tools:corpus:run --args="benchmark <path-to-labeled.tsv>"` |

SMS exports go in `data/` (gitignored). Never commit real messages.

## Builds

Two builds from one codebase. Both share the application id and debug key, so installing `sms` over `offline` keeps your data.

| Build | SMS permissions | How to install | What it does |
|---|---|---|---|
| `offline` | None | Open `app/build/outputs/apk/offline/debug/app-offline-debug.apk` on the phone | Manual ledger: daily limit, categories, lent, history, widget, alerts. Reads nothing. |
| `sms` | `READ_SMS`, `RECEIVE_SMS`, asked at runtime only after the in-app disclosure | Over USB: `./gradlew installSmsDebug`. For everyone else: Google Play, once Google approves the SMS Permissions Declaration. | Everything in `offline`, plus automatic capture from bank SMS. |

Google Play Protect blocks apps that *declare* SMS permissions when they're installed from a file (browser, Files, chat apps). That check runs at install time, before the app can show its consent screen, which is why the `sms` build installs over USB or from the Play Store instead.

### Distribution: Google Play
The target is Google Play, under the "SMS-based money management" exception to Google's SMS permission policy. The `sms` build is the one that ships. What Google requires, the open decisions and the risks are in [`docs/play-policy.md`](docs/play-policy.md); a draft privacy policy is in [`docs/privacy-policy-draft.md`](docs/privacy-policy-draft.md). Sideloading stays available for development and testing.

**Privacy, both builds:** no `INTERNET` permission, no account, no analytics, Android backup and device transfer disabled. SMS are processed on the phone only, and only messages from accounts you confirm are stored.

### Settings and offline tools
Settings includes weekly/monthly spending, category totals, a monthly budget, possible recurring payments, and balances explicitly reported by bank SMS. Reconciliation compares two reported balances when every intervening ledger movement has a readable direction. A repeated amount and payee at weekly or monthly intervals is a suggestion, not a subscription confirmation.

CSV and Excel exports include ledger rows without SMS bodies. Encrypted backups include ledger data, review items and settings. Choose a local destination and keep the backup password. Restore into an empty ledger and re-enable SMS capture after reviewing the restored accounts. The optional app lock accepts an enrolled biometric or device credential. The Room ledger uses SQLCipher with an Android Keystore-wrapped database password.

Run the local parser benchmark with `./gradlew :tools:corpus:run --args="benchmark /path/to/labeled.tsv"`. Use a private tab-separated file without a header, with direction (Debit, Credit or Skip), integer paise, and SMS body. It reports exact amount/direction precision and recall. Keep actual messages outside version control.
