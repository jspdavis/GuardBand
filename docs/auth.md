# Sign-in and email links

Since 2026-12-05 the app signs people in with **Google only**. The Google flow
itself (Credential Manager, the three layers, the SHA-1 each developer
registers, routing a first-time user to complete-profile) is in
[`../CLAUDE.md`](../CLAUDE.md), "Google sign-in". This file covers what is left
of email and password: what still runs, why, and the email-link machinery it
depends on. It replaces `forgot-password.md` and `email-verification.md`.

## 1. What was removed, and what is still here

**Removed (2026-12-05):** the email/password fields on Login, the sign-up
Account and Name screens, Forgot Password (`ui/forgot/`), Change password
(`ChangePasswordActivity`) and its row in Account information, and
`AuthRepository.login`, `sendPasswordReset` and `updatePassword`. Nothing in
the app can create a password account, sign in with one or ask for a reset
email any more.

**Still here, because a password account made before then can still have a
session on a phone:**

| What | Why it stays |
|---|---|
| `AuthRepository.reauthenticateWithPassword` and `dialog_reauth_password` | Delete account re-authenticates a password account with its password (`PASSWORD` wins a mixed account). A Google account goes back through the chooser instead. |
| The verification gate (`ui/verify/VerifyRequiredActivity`) and Account information's Verified / Resend | An unverified password account is still stopped before the tabs (§4). |
| The email-action App Link: `ResetPasswordActivity`, `ResetSuccessActivity`, `VerifyEmailActivity`, `EmailActionLink`, `ResetLinkParser`, `PasswordCriteria` | Opens any reset or verification email Firebase sends (§2). A dead reset link now leads back to Login; there is no request screen to send anyone to. |
| `AuthRepository.createAccount` and the "register" branch of `SignUpContactsActivity` / `SignUpConsentViewModel` | Only the deleted Name screen opened it, so it can no longer run. Left in place because the same two screens were the live complete-profile step. **On `feature/circles-roles` (2026-12-06) both screens are deleted**; `createAccount` and `UserProfileRepository.finalizeSignUp` remain with no caller and go in the password pass. |

Once the Email/Password provider is disabled in the Firebase Console, all of
the above can go in one pass.

## 2. The email-action App Link

Firebase sends every email action (`resetPassword`, `verifyEmail`,
`recoverEmail`, ...) to its own default handler:

```
https://guardband-aae65.firebaseapp.com/__/auth/action?mode=…&oobCode=…
```

The app claims that URL with an Android App Link onto `ResetPasswordActivity`,
**the one `exported="true"` Activity in the app**.

- **The project cannot move the link.** Changing the Console's action URL
  fails with `EMAIL_TEMPLATE_UPDATE_NOT_ALLOWED`, from the Console and the API
  alike, so the app claims Firebase's default handler. If it ever becomes
  editable, leave it at the default.
- **Host and path are declared once**, as `resetLinkHost` / `resetLinkPath` in
  `app/build.gradle.kts`, and pushed to the manifest (placeholders) and the
  parser (`BuildConfig`). The third copy, `hosting/public/.well-known/assetlinks.json`,
  is served, not built, so it is kept in step by hand.
- **An exact `android:path`, never `pathPrefix`.** `/__/auth/handler`, the
  OAuth redirect handler, is on the same host.
- **Never host a page of our own under `/__/`.** Firebase serves that prefix
  itself, so a deployed file there is never reached.
- **No `ActionCodeSettings`.** The plain calls let Firebase build a plain
  `https` link. Handle-code-in-app links needed Dynamic Links, which shut down
  on 25 August 2025.
- **Without the app** (a desktop browser, or a phone whose debug key is not in
  `assetlinks.json`), the same link opens Firebase's own page, which completes
  the action in the browser.

**Routing.** An intent filter cannot match on a query parameter, so
`EmailActionLink.routeOf` runs first: `verifyEmail`, and any mode the app does
not handle, go to the non-exported `VerifyEmailActivity`; `resetPassword` and
anything malformed stay on the reset screen.

**The parser is the trust boundary.** An intent filter is a router, not a
validator. `ResetLinkParser` and `EmailActionLink.paramsFrom` re-check scheme,
host, path, `mode` and a non-blank `oobCode`. They take a `String` and use
`java.net.URI` (so they are plain JVM tests), keep the **first** occurrence of
a repeated parameter (so an appended `mode=` cannot override Firebase's), and
fail with a bare `null` (the URL holds the code, so no reject path may
describe it). `applyEmailVerification` checks the code's kind with
`checkActionCode` before applying it.

**The `oobCode` lives only in the ViewModel**: never an Intent extra, saved
state, a log or analytics. It does not survive process death; the user taps
the email link again.

## 3. Hosting and fingerprints

- **Every developer's debug SHA-256 goes in `assetlinks.json`**, then Hosting
  is redeployed (`firebase deploy --only hosting --project guardband-aae65`).
  Four are there (James's and three teammates'). A missing one only means the
  link opens the browser on that build. A release SHA-256 is needed before any
  signed build.
- **The `ignore` list in `hosting/firebase.json` is deliberate.** Firebase's
  default includes `**/.*`, which drops `.well-known/` and gives a 404 and an
  App Link that never verifies. Do not tidy it back in.
- `assetlinks.json` must be served directly, as `application/json`, over HTTPS,
  with no redirect.
- Check a phone with `adb shell pm get-app-links com.example.guardband`
  (expect `verified`); re-check with
  `adb shell pm verify-app-links --re-verify com.example.guardband`.

## 4. The verification gate

`HomeViewModel` sends an unverified **password** account to
`VerifyRequiredActivity` (task cleared) before the tabs. Google accounts, and
accounts with no known provider, are never gated. The screen reloads the user
on every `onStart`, offers "I've verified my email", Resend (60 s cooldown on
an injected clock; `TooManyRequests` starts it, offline does not), Log Out,
and "Wrong email? Delete this account".

It is **a product gate, not a security boundary.** The Security Rules do not
check `auth.token.email_verified`, and must not on `users/$uid`: the full
sign-up wrote the profile before the user could have verified.

## 5. Rules that still hold

- **No typed-code password reset without a server, ever.** On the Spark plan
  there is nowhere trusted to mint, store and compare a code. Do not build the
  wireframe's five-box "Code Verification" screen. The `password_resets` node
  in the draft rules is a leftover, not a design.
- **Never log** a token, a code, a reset or verification URL, an email or a
  uid.
