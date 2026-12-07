# Sign-up flow

What a new account goes through after its first Google sign-in: who writes
what, the files, the shared design and the decisions behind it. The rules
that govern it are also in [`../CLAUDE.md`](../CLAUDE.md) under "Contacts and
profile data". Sign-in itself is in [`auth.md`](auth.md).

> **On `feature/circles-roles` (2026-12-06) this flow is gone.** `ui/signup/`
> (Contacts, Consent, Welcome, `SignUpStepHeader`), their tests, their layouts
> except `activity_signup_consent.xml` (which `ConsentRequiredActivity` still
> inflates) and their manifest entries were deleted. A new account now goes
> Login → Loading → Home, whose gate sends it to the consent screen and then
> to onboarding ([circles.md](circles.md) §3); contacts are added later from
> the Safety tab. `finalizeSignUp` and `createAccount` remain, uncalled, until
> the password code goes ([auth.md](auth.md) §1). The rest of this file is
> what `mvvm-main` still has.

**Since 2026-12-05 there is no email sign-up.** The Account and Name steps
were removed with Google-only sign-in; the Google account supplies the name
and the email.


## The journey

```
Login ──"Sign in with Google", first-time user──> Contacts ──> Consent ──> Welcome ──> Loading ──> Home
                                                  (complete-profile mode, no step indicator)
```

A returning Google user goes straight to Loading and Home.

## Who writes what

**Contacts writes nothing.** It collects and passes the list along. **Consent
is the only screen that touches Firebase:** `finalizeSignUp` commits the
profile, every contact and the consent record in **one atomic multi-path
write**, for the uid and email of the **live session**, never Intent extras.

That is why:

- abandoning the step leaves no contacts and no consent behind (the account
  itself already exists, made by the Google sign-in);
- `SignUpContactsViewModel` takes **no repositories at all**;
- an account that abandons it meets the consent gate on its next launch
  (CLAUDE.md, "Consent gate").

## 1. Files

| Screen | Classes | Layout |
|---|---|---|
| Contacts | `SignUpContactsActivity` / `ViewModel` / `UiState` / `Event` | `activity_signup_contacts.xml` |
| Consent | `SignUpConsentActivity` / `ViewModel` / `UiState` / `Event` | `activity_signup_consent.xml` |
| Shared header | `SignUpStepHeader` | `view_signup_step_header.xml` |

**A dormant branch.** Both screens still carry the old email-sign-up mode
(`EXTRA_PASSWORD`, `createAccount`, the `accountCreated` retry guard). Only
the removed Name screen opened it, so it cannot run. It was left in place
because the same screens are the live complete-profile step; remove it in
the same pass as the rest of the password code ([`auth.md`](auth.md) §1).

## 2. The shared design

- `view_signup_step_header.xml`, bound by `SignUpStepHeader`. Complete-profile
  mode calls `bindBackOnly(activity)`, which hides the step indicator.
- `themes.xml`: `Widget.GuardBand.SignUpStep` (the page frame),
  `.SignUpContinue`, and `TextAppearance.GuardBand.SignUpTitle` /
  `.SignUpSubtitle`.

The Contacts step **reuses the Contacts tab's** `ContactAdapter`,
`item_contact.xml` and `dialog_contact_editor.xml`. Don't fork them: the two
screens drifting is exactly what the reuse prevents.

## 3. Decisions, and why — please don't silently reverse these

**Location was removed entirely.** `User.location`, `users/{uid}/location`, the
whole `SignUpLocation*` screen, the Profile row and the Track chip's location
line are gone. A city typed once is worse than nothing beside the band's own
GPS. CLAUDE.md says not to reintroduce it without deciding what reads it.

**Sign-up requires one contact, the same as the Contacts tab.**
`SignUpContactsViewModel.MIN_AT_SIGNUP` is `InputValidator.MIN_CONTACTS`,
which is 1. The Contacts tab's repository-level minimum still protects the
**stored** record: its last contact cannot be deleted.

**Consent is recorded, not just ticked.** `finalizeSignUp` writes
`users/{uid}/consent/{accepted, acceptedAt, version}` in the same atomic commit,
so a profile can never exist without one. `acceptedAt` is
`ServerValue.TIMESTAMP`, not the handset clock. **Bump
`UserProfileRepository.CONSENT_VERSION` whenever
`label_signup_consent_statement` changes what is being agreed to.**

**No Skip.** Every step is required, so a Skip control would always refuse.

## 4. How the step carries its data

Intent extras, matching the project convention. `EmergencyContact` is
`Parcelable` (via `kotlin-parcelize`) so the staged list can ride from
Contacts to Consent. Explicit intents to in-app components do not leave the
process, and nothing logs them.
