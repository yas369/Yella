# Google Play: SMS permission policy and submission plan

**Decision (2026-12-09):** the app ships on Google Play, not as sideload-only. This file is the T0 deliverable from `tasks/todo.md`. It lists what Google requires, how the app meets it, and what is still unknown.

Checked against Google's Play Console Help on 2026-12-09. Re-read the live policy right before you submit, because the policy has changed before and says its exceptions are temporary.

## 1. The route we are using

Google restricts `READ_SMS` and `RECEIVE_SMS` to apps that are the default SMS handler, plus a list of exceptions. Yella is not a default SMS app, so it relies on the exception called **SMS-based money management** (example Google gives: budget tracking).

| Point | What Google says | Where we stand |
|---|---|---|
| Eligible permissions | `READ_SMS`, `RECEIVE_MMS`, `RECEIVE_SMS`, `RECEIVE_WAP_PUSH` for this exception | We declare only `READ_SMS` and `RECEIVE_SMS` (`app/src/sms/AndroidManifest.xml`). Nothing else SMS-related. |
| Not the default handler | The app must not be the default SMS handler to use an exception | True. |
| Core functionality | The permission must enable the exception's core functionality | Reading bank SMS to build the ledger is the main purpose of the app. |
| No alternative | No other method can currently provide that functionality | SMS Retriever and SMS User Consent only deliver one-time codes. They cannot read bank transaction messages. Write this argument into the declaration. |
| Data handling | Budgeting apps may not take non-financial or personal SMS history off the device | The app has no `INTERNET` permission, and only messages from accounts the user confirms are stored. This is our strongest point. |
| Review | The exception is temporary and needs Google Play review and approval | Approval is not guaranteed and can be withdrawn. Plan for a rejection and a resubmission. |
| Declaration | Declare in Play Console using the Permissions Declaration Form. Submit again if the use changes. Undeclared use can lead to suspension | To do (T25). |

Sources: [SMS and Call Log permissions policy](https://support.google.com/googleplay/android-developer/answer/10208820), [permitted uses and exceptions](https://support.google.com/googleplay/android-developer/answer/9047303).

## 2. Which build goes to Play

Ship the **`sms` flavor** as the one Play listing. It has the same features as `offline` and falls back to manual mode when SMS permission is denied. The `offline` flavor keeps the same application id, so it cannot be a second Play listing. Keep it for sideload and testing.

Play Protect's block on SMS-permission apps installed from a file (see README) does not apply to installs from Play.

## 3. Account and release gates

| Gate | Detail | Status |
|---|---|---|
| Developer account | $25 one-time fee. Personal or organization account? | **Open: decide** |
| Closed test | A personal account created after 13 Nov 2023 must run a closed test with at least 12 testers opted in continuously for 14 days before it can apply for production. Organization accounts are exempt. Budget about three weeks for a first launch | **Open: find 12 testers** |
| App bundle | Play takes an AAB. `.github/workflows/release.yml` builds APKs for GitHub Releases only | To do (T31) |
| Store name | Code and docs say "SMS Ledger", the repo and release files say "Yella". The listing name has to be one of them | **Open: decide** |
| Target API | `targetSdk = 36` | OK today. Re-check at submission. |

## 4. What the review will look at (from the earlier T0 notes; confirm in Console)

- [ ] Prominent in-app disclosure before the system permission dialog. It exists: `ui/onboarding/CaptureSetup.kt`. The wording must match what the app really does.
- [ ] A public privacy policy URL. A draft is in `docs/privacy-policy-draft.md`. It has to be hosted (for example GitHub Pages) and linked in Console and in the app.
- [ ] Data safety form: no data collected or shared off the device.
- [ ] Permissions Declaration Form with the core-functionality and no-alternative arguments from section 1.
- [ ] A short demo video of the SMS flow, if the form asks for one.
- [ ] Release build has no `INTERNET` permission (`aapt dump permissions`).
- [ ] No SMS text in logs in the release build.

## 5. Risks, in order

1. **Rejection of the declaration.** Google's summary of this policy is strict, and the exception is described as temporary. Keep the offline/manual mode fully usable so a rejection does not leave you with nothing to ship.
2. **The 14-day closed test** is the longest wait and needs people, not code.
3. **Policy drift.** Re-read the live policy before submitting.
