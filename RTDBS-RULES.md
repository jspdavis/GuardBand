{
  "//": [
    "GuardBand Realtime Database Security Rules.",
    "",
    "CIRCLES AND ROLES (feature/circles-roles, 2026-12-06). PUBLISHED:",
    "confirmed live on 2026-12-07 (the Console holds the ruleset of commit",
    "7d779f7; confirmed by the team, not diffed by an agent). Builds older",
    "than this branch read and write nodes these rules no longer have.",
    "Section 12 of docs/database-rules.md describes this ruleset and its",
    "emulator cases; section 9 is the last earlier text on record.",
    "",
    "SAFETY TAB (feature/safety-tab, 2026-12-09). PUBLISHED by Jul: adds",
    "devices/$deviceId/contacts and nothing else, with the list tightening",
    "of the same day (recorded 2026-12-10 on Jul's word, not diffed).",
    "Section 12.1 of docs/database-rules.md.",
    "",
    "ONE CIRCLE PER BAND (feature/single-circle, 2026-12-10). NOT PUBLISHED:",
    "a Circle's id is its band's id, so a band has at most one; it has no",
    "name; bandId never changes; the band's owner may read the Circle node",
    "even while it is absent. Builds older than this branch can no longer",
    "create a Circle (push id, name) or rename one. Section 13 of",
    "docs/database-rules.md. The ruleset before it is",
    "docs/rules-archive/RTDBS-RULES-CONSOLE.pre-single-circle.json.",
    "",
    "PHONE NUMBERS AND PRIMARY GUARDIANS (feature/single-circle, Batch B,",
    "2026-12-10). NOT PUBLISHED. Additive to the one-Circle-per-band rules:",
    "users/$uid/phone (a PH mobile, unverified), circlePhones/$circleId/$uid",
    "(a guardian's number, readable by the Circle's owner and that guardian",
    "only), circles/$circleId/primaryGuardians/{0|1|2} (written by the owner;",
    "a guardian may drop its own slot), and leaving or removal must also",
    "clear the member's slot and phone copy. Section 14 of",
    "docs/database-rules.md.",
    "",
    "ACKNOWLEDGEMENTS (feature/single-circle, Batch C1, 2026-12-10). NOT",
    "PUBLISHED. Additive to Batch B: incidentAcks/$deviceId/$sequenceId/$uid",
    "= { at }, a guardian's 'I'm on it' for one panic. Written only by that",
    "guardian, while it may read the band, and only for a PANIC in the",
    "band's history; deleted by that guardian or the band's owner. Section",
    "15 of docs/database-rules.md. incidentStatus gains an optional 'by',",
    "the writer's own uid (section 15.3).",
    "",
    "LIVE INCIDENT PAGE (feature/web-share, 2026-12-12). NOT PUBLISHED.",
    "Additive: devices/$deviceId/shareToken (written once by the band's",
    "owner, read by the band and its owner) and shares/$token (the page's",
    "data: public to a token holder while under 2 hours old, written only",
    "by the band that holds the token). Section 18 of",
    "docs/database-rules.md; the contract is docs/web-share.md.",
    "",
    "This file, with every '//' key stripped, is meant to BE the live",
    "ruleset. The Console rejects the '//' keys, so strip them before",
    "pasting. RTDBS-RULES-CONSOLE.json is that stripped copy, generated from",
    "this file; never edit it by hand.",
    "",
    "Project guardband-aae65, asia-southeast1, Spark plan.",
    "Related: CLAUDE.md, docs/circles.md, docs/privacy-and-consent.md,",
    "SCHEMA.md (the devices payload contract, which is authoritative for",
    "that shape)."
  ],
  "// The model in one paragraph": [
    "Circles are the only way one account sees another account's band. A",
    "Circle belongs to one wearer (ownerUid) and to that wearer's band",
    "(bandId), and its id IS the band's id, so a band has one Circle at",
    "most (2026-12-10); everyone else in it is a guardian who joined with an",
    "invite code. A band is a Firebase anonymous user whose uid is its device id; it",
    "writes its own latest and history. The account that pairs it writes",
    "devices/{id}/ownerUid once, and then the band's command and contacts",
    "(the copy the band texts from). Who may read a band's reports is the",
    "band itself, its owner, and the guardians listed under",
    "deviceViewers/{id}, one entry per Circle that gives them the access;",
    "its command and contacts, only the band and its owner.",
    "",
    "Rules cannot search, so every 'is this account allowed' question is",
    "answered by a record at a known path: devices/{id}/ownerUid,",
    "circles/{c}/members/{uid}, userCircles/{uid}/{c}, invites/{code},",
    "deviceViewers/{id}/{uid}/{c}.",
    "",
    "users/{role} is a UI hint and is never trusted here. 'Guardians cannot",
    "create Circles' is enforced by requiring the creator to own the band the",
    "Circle is for."
  ],
  "// Why consent is not required here": [
    "It is tempting to add",
    "  users/$uid/.validate: newData.hasChildren(['consent'])",
    "so a profile can never exist without one. It is NOT added, because a",
    "legitimate path writes a profile with no consent child:",
    "ProfileProvisioning.ensureProfile calls saveProfile (name + email only)",
    "on any sign-in where users/{uid} is confirmed absent. That rule would",
    "fail those writes and leave the user with no profile at all."
  ],
  "rules": {
    "users": {
      "$uid": {
        "//": [
          "Owner-only, and that single .write is also what lets the owner",
          "DELETE their whole record (Delete account's marker write). RTDB",
          "does not evaluate .validate rules when newData is null.",
          "",
          "Never by an anonymous account (2026-12-06): a band signs in",
          "anonymously and has no profile; anyone can make an anonymous",
          "account once Anonymous sign-in is on. Same on every write below",
          "that an app account makes: a band only reports.",
          "",
          "Nobody else reads any of it: Circle members see each other's name",
          "and photo through the copy each member keeps in its own member",
          "record (circles/{c}/members/{uid}), so no cross-account read is",
          "needed here."
        ],
        ".read": "auth != null && auth.uid == $uid",
        ".write": "auth != null && auth.uid == $uid && auth.token.firebase.sign_in_provider !== 'anonymous'",
        "name": {
          ".validate": "newData.isString() && newData.val().length <= 100"
        },
        "email": {
          ".validate": "newData.isString() && newData.val().length <= 254"
        },
        "photoUrl": {
          ".validate": "newData.isString() && newData.val().length <= 512 && newData.val().beginsWith('https://')"
        },
        "role": {
          "//": "A UI hint chosen at first sign-in. Never trusted by a rule.",
          ".validate": "newData.val() === 'guardian' || newData.val() === 'wearer'"
        },
        "band": {
          "//": [
            "The one band this account wears. It must be a band this account",
            "owns, in the same write or already."
          ],
          ".validate": "newData.isString() && newData.val().matches(/^[A-Za-z0-9_-]{4,64}$/) && newData.parent().parent().parent().child('devices').child(newData.val()).child('ownerUid').val() === $uid"
        },
        "phone": {
          "//": [
            "The account's own mobile number (2026-12-10), as the app stores",
            "it: +639 and nine digits, the Safety tab's form. Unverified: it",
            "is what the person typed. Private like the rest of users/$uid;",
            "the copy a guardian shares with a wearer is circlePhones."
          ],
          ".validate": "newData.isString() && newData.val().matches(/^\\+639[0-9]{9}$/)"
        },
        "displayName": {
          "//": [
            "The account's display name (2026-12-12): a nickname its Circles",
            "see in place of its name, 1 to 20 characters, no space at either",
            "end, one line (DisplayNameWritePlan). Absent means the first name",
            "shows. Private here; the copy its Circles read is",
            "circles/{c}/members/{uid}/displayName, rewritten in the same write."
          ],
          ".validate": "newData.isString() && newData.val().length >= 1 && newData.val().length <= 20 && !newData.val().beginsWith(' ') && !newData.val().endsWith(' ') && !newData.val().contains('\\n') && !newData.val().contains('\\r') && !newData.val().contains('\\t')"
        },
        "emergency_contacts": {
          "$contactId": {
            "//": [
              "Counts cannot be enforced here: RTDB rules cannot count",
              "children, so InputValidator.MIN_CONTACTS (1) stays the",
              "repository's job (there is no upper cap). These rules only",
              "police the shape of one contact."
            ],
            ".write": "auth != null && auth.uid == $uid && auth.token.firebase.sign_in_provider !== 'anonymous'",
            ".validate": "newData.hasChildren(['name','phone'])",
            "name": {
              ".validate": "newData.isString() && newData.val().length > 0 && newData.val().length <= 100"
            },
            "phone": {
              "//": [
                "MUST stay in step with InputValidator.normalizePhoneToE164,",
                "which is what decides the stored form. The app normalises",
                "BEFORE writing (ContactFields.validated), so this matches the",
                "stored value, never what the user typed:",
                "",
                "  09171234567   -> +639171234567",
                "  639171234567  -> +639171234567",
                "  +639171234567 -> +639171234567",
                "",
                "The app's rule, in its own words:",
                "  PH mobile  ^\\+639[0-9]{9}$          (always stored this way)",
                "  otherwise  ^\\+[0-9]{8,15}$  E.164, stored as typed,",
                "             EXCEPT anything starting +63 that is not a",
                "             PH mobile, which the app refuses outright.",
                "",
                "That exception needs a negative lookahead, which RTDB's",
                "regex does not have, so the non-PH branch is split by first",
                "digit instead:",
                "  [0-57-9][0-9]{7,14}      first digit not 6",
                "  6[0-24-9][0-9]{6,13}     first 6, second not 3",
                "Both give 8 to 15 digits in total.",
                "",
                "A landline such as +6321234567 is refused, here and in the",
                "app: an emergency contact has to be reachable by SMS."
              ],
              ".validate": "newData.isString() && newData.val().matches(/^\\+(639[0-9]{9}|[0-57-9][0-9]{7,14}|6[0-24-9][0-9]{6,13})$/)"
            },
            "relationship": {
              "//": "Optional. Stored as an empty string when left blank, never removed.",
              ".validate": "newData.isString() && newData.val().length <= 50"
            },
            "emergency": {
              "//": "Emergency designation flag. Starred contacts. Defaults to false when absent.",
              ".validate": "newData.isBoolean()"
            },
            "favorite": {
              "//": "Legacy alias for emergency designation flag.",
              ".validate": "newData.isBoolean()"
            },
            "$other": {
              ".validate": false
            }
          }
        },
        "consent": {
          "//": [
            "Written by UserProfileRepository.recordConsent (or the dormant",
            "finalizeSignUp) in one atomic write. All three children are",
            "required together: a partial write would leave a record that",
            "cannot say what was agreed to, or when."
          ],
          ".validate": "newData.hasChildren(['accepted','acceptedAt','version'])",
          "accepted": {
            "//": "true only. A stored 'false' is not a consent record, it is noise.",
            ".validate": "newData.isBoolean() && newData.val() == true"
          },
          "acceptedAt": {
            "//": [
              "ServerValue.TIMESTAMP, which the server resolves to a number",
              "before these rules run. Bounded above by now so a client",
              "cannot date its consent into the future."
            ],
            ".validate": "newData.isNumber() && newData.val() <= now"
          },
          "version": {
            "//": [
              "A STRING, matching UserProfileRepository.CONSENT_VERSION, so",
              "that \"1.10\" can follow \"1.9\" instead of sorting before it.",
              "Deliberately loose about the digits: pinning it to the current",
              "version would reject every older record on any future write."
            ],
            ".validate": "newData.isString() && newData.val().matches(/^[0-9]{1,3}\\.[0-9]{1,3}$/)"
          },
          "$other": {
            ".validate": false
          }
        }
      }
    },
    "devices": {
      "//": [
        "The band writes its own data: latest and history only under its own",
        "id, and only signed in anonymously (a band, never an app account).",
        "The account that pairs it writes ownerUid, once. guardband-001, the",
        "old shared demo band, is retired: no rule below lets anyone read or",
        "write it (no account can be its owner, and no band has that uid)."
      ],
      "$deviceId": {
        ".validate": "$deviceId.matches(/^[A-Za-z0-9_-]{4,64}$/)",
        "ownerUid": {
          "//": [
            "Write-once, by a signed-in app account (not a band, not the band",
            "itself). Never cleared: a band that changes hands gets a new",
            "identity, so a new owner can never read the old wearer's",
            "history. Readable while unclaimed or by its owner, so the app",
            "can tell 'free' from 'someone else's' before it tries."
          ],
          ".read": "auth != null && (!data.exists() || data.val() === auth.uid)",
          ".write": "auth != null && !data.exists() && newData.val() === auth.uid && auth.uid !== $deviceId && $deviceId !== 'guardband-001' && auth.token.firebase.sign_in_provider !== 'anonymous'",
          ".validate": "newData.isString()"
        },
        "latest": {
          "//": [
            "Written by the band itself, never deleted by it. Deleted only by",
            "the band's owner while the account carries the deletion marker",
            "(Delete account, after its marker write and before the Auth",
            "delete). The owner can set that marker at any time, so this is",
            "'the owner may wipe after starting a deletion', not a",
            "server-checked deletion: docs/database-rules.md section 12."
          ],
          ".read": "auth != null && (auth.uid === $deviceId || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid || root.child('deviceViewers').child($deviceId).child(auth.uid).exists())",
          ".write": "auth != null && ((auth.uid === $deviceId && auth.token.firebase.sign_in_provider === 'anonymous' && newData.exists()) || (!newData.exists() && root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid && root.child('users').child(auth.uid).child('deletion_pending').val() === true))",
          ".validate": "newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
          "schemaVersion": {
            ".validate": "newData.isString()"
          },
          "deviceId": {
            "//": "The band's own id, the same as the path (SCHEMA.md v1.0; both senders do).",
            ".validate": "newData.val() === $deviceId"
          },
          "type": {
            ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
          },
          "timestamp": {
            "//": "ISO 8601 UTC, with or without milliseconds: SCHEMA.md's example has none, the Mock Sender and the firmware send three.",
            ".validate": "newData.isString() && newData.val().matches(/^[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])T([01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](\\.[0-9]{1,3})?Z$/)"
          },
          "location": {
            "//": [
              "Optional here, although SCHEMA.md lists it as required: the",
              "firmware leaves it out when it has no GPS fix and",
              "SIMULATE_WITHOUT_FIX is false, and the app reads a report",
              "without one. When present it is complete and in range."
            ],
            ".validate": "newData.hasChildren(['lat','lng','accuracyMeters'])",
            "lat": {
              ".validate": "newData.isNumber() && newData.val() >= -90 && newData.val() <= 90"
            },
            "lng": {
              ".validate": "newData.isNumber() && newData.val() >= -180 && newData.val() <= 180"
            },
            "accuracyMeters": {
              ".validate": "newData.isNumber() && newData.val() >= 0"
            },
            "$other": {
              ".validate": false
            }
          },
          "sequenceId": {
            ".validate": "newData.isNumber()"
          },
          "battery": {
            ".validate": "newData.hasChildren(['percent','isCharging'])",
            "percent": {
              ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
            },
            "isCharging": {
              ".validate": "newData.isBoolean()"
            },
            "$other": {
              ".validate": false
            }
          },
          "$other": {
            "//": "SCHEMA.md v1.0 defines no other field, and neither sender writes one.",
            ".validate": false
          }
        },
        "history": {
          "//": [
            "The .read HERE, on history itself, is load-bearing: a child's",
            ".read never grants the list, and the alert screens and the mock",
            "sender both read the list.",
            "",
            "Append-only for the band. The .write here is only the owner's",
            "wipe, under the same deletion-marker condition as latest.",
            "",
            "The index serves the alert screens' typed reads (2026-12-11,",
            "AlertRepository.observeAlerts): orderByChild('type').equalTo(...),",
            "one per shown type, so tracking updates never fill their window.",
            "An index grants nothing; without it the SDK reads the whole",
            "history and filters on the phone."
          ],
          ".indexOn": "type",
          ".read": "auth != null && (auth.uid === $deviceId || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid || root.child('deviceViewers').child($deviceId).child(auth.uid).exists())",
          ".write": "auth != null && !newData.exists() && root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid && root.child('users').child(auth.uid).child('deletion_pending').val() === true",
          "$sequenceId": {
            "//": "Append-only: a new entry may be written, never overwritten or deleted.",
            ".write": "!data.exists() && auth != null && auth.uid === $deviceId && auth.token.firebase.sign_in_provider === 'anonymous'",
            ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
            "schemaVersion": {
              ".validate": "newData.isString()"
            },
            "deviceId": {
              "//": "The band's own id, the same as the path (SCHEMA.md v1.0; both senders do).",
              ".validate": "newData.val() === $deviceId"
            },
            "type": {
              ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
            },
            "timestamp": {
              "//": "ISO 8601 UTC, with or without milliseconds: SCHEMA.md's example has none, the Mock Sender and the firmware send three.",
              ".validate": "newData.isString() && newData.val().matches(/^[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])T([01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](\\.[0-9]{1,3})?Z$/)"
            },
            "location": {
              "//": [
                "Optional here, although SCHEMA.md lists it as required: the",
                "firmware leaves it out when it has no GPS fix and",
                "SIMULATE_WITHOUT_FIX is false, and the app reads a report",
                "without one. When present it is complete and in range."
              ],
              ".validate": "newData.hasChildren(['lat','lng','accuracyMeters'])",
              "lat": {
                ".validate": "newData.isNumber() && newData.val() >= -90 && newData.val() <= 90"
              },
              "lng": {
                ".validate": "newData.isNumber() && newData.val() >= -180 && newData.val() <= 180"
              },
              "accuracyMeters": {
                ".validate": "newData.isNumber() && newData.val() >= 0"
              },
              "$other": {
                ".validate": false
              }
            },
            "sequenceId": {
              ".validate": "newData.isNumber()"
            },
            "battery": {
              ".validate": "newData.hasChildren(['percent','isCharging'])",
              "percent": {
                ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
              },
              "isCharging": {
                ".validate": "newData.isBoolean()"
              },
              "$other": {
                ".validate": false
              }
            },
            "$other": {
              "//": "SCHEMA.md v1.0 defines no other field, and neither sender writes one.",
              ".validate": false
            }
          }
        },
        "command": {
          "//": "The firmware's LED node. Written by the owner, read by the band.",
          ".read": "auth != null && (auth.uid === $deviceId || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid)",
          ".write": "auth != null && root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid",
          "led": {
            ".validate": "newData.isBoolean()"
          },
          "$other": {
            ".validate": false
          }
        },
        "contacts": {
          "//": [
            "The band's copy of its wearer's emergency contacts (Safety tab,",
            "2026-12-09): the people the band texts when its panic button is",
            "pressed. The app writes it whole, in the same multi-path update as",
            "users/{uid}/emergency_contacts, so the two cannot drift apart.",
            "",
            "Read by the band itself and its owner only: no deviceViewers",
            "branch, so guardians cannot read it, and no other band can.",
            "Written by the owner only, never by the band (it is anonymous),",
            "and deleted by the owner at any time, which is all Delete account",
            "needs: no deletion-marker condition, unlike latest and history.",
            "",
            "Owner is read from newData, not root, so the claim that writes",
            "ownerUid may write the first copy in the same commit. ownerUid is",
            "write-once, so newData and root agree on every later write.",
            "",
            "At most three entries: rules cannot count children, so the list",
            "has fixed keys 0, 1 and 2 and nothing else. updatedAt must be the",
            "server's time, so a present-but-empty copy (no list) still says",
            "when the owner last wrote it. Two phones writing at once: the last",
            "write wins (docs/database-rules.md section 12)."
          ],
          ".read": "auth != null && (auth.uid === $deviceId || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid)",
          ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && newData.parent().child('ownerUid').val() === auth.uid",
          ".validate": "newData.hasChildren(['updatedAt'])",
          "updatedAt": {
            ".validate": "newData.val() === now"
          },
          "wearerName": {
            "//": "The wearer's first name only, for the alert text. In step with BandContactsCopy.MAX_WEARER_NAME_LENGTH.",
            ".validate": "newData.isString() && newData.val().length > 0 && newData.val().length <= 40"
          },
          "list": {
            "//": "An object or absent, never a string or a number: a value with no children would skip every $index check.",
            ".validate": "newData.hasChildren()",
            "$index": {
              ".validate": "$index.matches(/^[0-2]$/) && newData.hasChildren(['name','phone'])",
              "name": {
                ".validate": "newData.isString() && newData.val().length > 0 && newData.val().length <= 100"
              },
              "phone": {
                "//": [
                  "MUST stay in step with SafetyContactRules.normalizePhone:",
                  "the stored form only, one branch per country inside the",
                  "group. Today: Philippine mobiles, +639 and nine digits.",
                  "Add a country as another '|' branch, and as another",
                  "SafetyContactRules.PhoneCountry, in the same commit."
                ],
                ".validate": "newData.isString() && newData.val().matches(/^\\+(639[0-9]{9})$/)"
              },
              "$other": {
                ".validate": false
              }
            }
          },
          "$other": {
            ".validate": false
          }
        },
        "shareToken": {
          "//": [
            "The band's share token (feature/web-share, 2026-12-12): the key of",
            "its live incident page, shares/{token}, and the part after '#' in",
            "the tracking link. 16 random bytes from SecureRandom, base64url, so",
            "22 characters. Written by the band's owner (an app account), once:",
            "in the pairing write, or later by the Home gate's ensure step. Read",
            "by the band (which mirrors its incidents there) and its owner",
            "(which shows the link) only: no deviceViewers branch, so guardians",
            "never read it. Deleted only under the deletion marker (Delete",
            "account's band wipe), which ends the band's right to write its",
            "share. Owner read from newData, as for contacts, so the claim that",
            "writes ownerUid may write the token in the same commit.",
            "docs/database-rules.md section 18, docs/web-share.md."
          ],
          ".read": "auth != null && (auth.uid === $deviceId || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid)",
          ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && newData.parent().child('ownerUid').val() === auth.uid && (!data.exists() || (!newData.exists() && root.child('users').child(auth.uid).child('deletion_pending').val() === true))",
          ".validate": "newData.isString() && newData.val().matches(/^[A-Za-z0-9_-]{22}$/)"
        }
      }
    },
    "incidentStatus": {
      "//": [
        "Active / Acknowledged / Resolved for a panic, set by the band's owner",
        "or any guardian who may read the band. Moved here from",
        "devices/{id}/status so that nothing but the band writes under",
        "devices/."
      ],
      "$deviceId": {
        ".read": "auth != null && (root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid || root.child('deviceViewers').child($deviceId).child(auth.uid).exists())",
        "$sequenceId": {
          ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && (root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid || root.child('deviceViewers').child($deviceId).child(auth.uid).exists())",
          ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['status','updatedAt'])",
          "status": {
            ".validate": "newData.val() === 'ACTIVE' || newData.val() === 'ACKNOWLEDGED' || newData.val() === 'RESOLVED'"
          },
          "updatedAt": {
            ".validate": "newData.isNumber() && newData.val() <= now"
          },
          "by": {
            "//": [
              "Who set the status (Batch C1, 2026-12-10): optional, so a status",
              "from an older build still saves without it, and when present it",
              "must be the writer's own uid. The app ends a panic alarm on",
              "RESOLVED only when by is the band's owner or a current primary",
              "guardian; who may write a status does not change."
            ],
            ".validate": "newData.isString() && newData.val() === auth.uid"
          },
          "$other": {
            ".validate": false
          }
        }
      }
    },
    "incidentAcks": {
      "//": [
        "A guardian's Acknowledge of one panic (Batch C1, 2026-12-10):",
        "incidentAcks/{band}/{seq}/{uid} = { at }. It stops the alarm on the",
        "guardians' phones and shows '<name> is on it'. Read like",
        "incidentStatus: the band's owner and its viewers. Written only by",
        "the guardian it names, while it holds a deviceViewers entry for the",
        "band (so never the wearer, a stranger or the band), and only when",
        "history/{seq} is a PANIC. Deleted by that guardian (leaving) or by",
        "the band's owner (removal, the panic records wipe, Delete account),",
        "entry by entry. Rules cannot list a guardian's entries, so clearing",
        "them on leaving or removal is the app's job, not a rule's."
      ],
      "$deviceId": {
        ".read": "auth != null && (root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid || root.child('deviceViewers').child($deviceId).child(auth.uid).exists())",
        "$sequenceId": {
          "$uid": {
            ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && ((newData.exists() && auth.uid === $uid && root.child('deviceViewers').child($deviceId).child($uid).exists() && root.child('devices').child($deviceId).child('history').child($sequenceId).child('type').val() === 'PANIC') || (!newData.exists() && (auth.uid === $uid || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid)))",
            ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['at'])",
            "at": {
              ".validate": "newData.isNumber() && newData.val() <= now"
            },
            "$other": {
              ".validate": false
            }
          }
        }
      }
    },
    "circles": {
      "$circleId": {
        "//": [
          "Only members read a Circle. Only an account that owns a band can",
          "create one, for that band, with itself as its only member (the",
          "wearer). Only the owner manages its invite or deletes it, and the",
          "owner never leaves: deleting is how an owner goes. A guardian",
          "joins by adding itself, with an invite for this Circle less than",
          "24 hours old, in the same write as memberCount + 1.",
          "",
          "One Circle per band (2026-12-10): $circleId is the band's id.",
          "Created only by the account that owns that band, in the same write",
          "as the claim or already (newData, not root, so the claim and the",
          "Circle land together), and only while absent: a second create for",
          "the same band is refused, which is what makes 'one per band' a rule",
          "and not just the app's habit. The band's owner may read the node",
          "while it is absent, so the app can tell 'not made yet' from",
          "'refused'. No name: the app shows the wearer's first name."
        ],
        ".read": "auth != null && (data.child('members').child(auth.uid).exists() || root.child('devices').child($circleId).child('ownerUid').val() === auth.uid)",
        ".write": "auth != null && ((!data.exists() && newData.exists() && auth.token.firebase.sign_in_provider !== 'anonymous' && newData.child('bandId').val() === $circleId && newData.child('ownerUid').val() === auth.uid && newData.parent().parent().child('devices').child($circleId).child('ownerUid').val() === auth.uid && newData.child('memberCount').val() === 1 && newData.child('members').child(auth.uid).child('role').val() === 'wearer') || (data.exists() && !newData.exists() && data.child('ownerUid').val() === auth.uid))",
        ".validate": "newData.hasChildren(['ownerUid','bandId','createdAt','memberCount'])",
        "ownerUid": {
          "//": "Set at creation only. There is no hand-over.",
          ".validate": "newData.isString()"
        },
        "bandId": {
          "//": "Always the Circle's own id, and never changed: pairing another band deletes this Circle and creates that band's.",
          ".validate": "newData.isString() && newData.val() === $circleId"
        },
        "createdAt": {
          ".validate": "newData.isNumber() && newData.val() <= now"
        },
        "activeInvite": {
          "//": "The owner's current code, so it can be shown and revoked.",
          ".write": "auth != null && data.parent().child('ownerUid').val() === auth.uid",
          ".validate": "newData.isString() && newData.val().matches(/^[A-Z2-9]{8}$/)"
        },
        "activeInviteExpiresAt": {
          "//": "For display only. The join rule reads the invite's own createdAt and expiresAt.",
          ".write": "auth != null && data.parent().child('ownerUid').val() === auth.uid",
          ".validate": "newData.isNumber()"
        },
        "memberCount": {
          "//": [
            "The 10-member cap. Rules cannot count children, so every join",
            "must move this up by exactly one, in the same write as the new",
            "member, and every leave down by one. Two joins at once: the",
            "second fails and retries. Readable by any signed-in account,",
            "because a guardian who is not yet a member has to read it to",
            "join; it says nothing but a number."
          ],
          ".read": "auth != null",
          ".write": "auth != null && ((newData.val() === data.val() + 1 && !data.parent().child('members').child(auth.uid).exists() && newData.parent().child('members').child(auth.uid).exists()) || (newData.val() === data.val() - 1 && data.parent().child('members').child(auth.uid).exists() && !newData.parent().child('members').child(auth.uid).exists()) || (newData.val() === data.val() - 1 && data.parent().child('ownerUid').val() === auth.uid))",
          ".validate": "newData.isNumber() && newData.val() >= 1 && newData.val() <= 10"
        },
        "members": {
          "$uid": {
            "//": [
              "Join: only yourself, as a guardian, with an invite for this",
              "Circle that is live by both its times: a numeric server",
              "createdAt under 24 hours old AND a numeric expiresAt still in",
              "the future (2026-12-07: two times that can disagree must both",
              "say live), and memberCount + 1 in the same write. Refresh: yourself, role unchanged (your name",
              "and photo). Leave or remove: yourself (unless you are the",
              "owner) or the owner, with memberCount - 1, and only once the",
              "deviceViewers entry this membership gave is gone in the same",
              "write - otherwise a guardian could leave and keep reading the",
              "band. (Deleting the whole Circle is the owner's write at",
              "circles/$circleId and is not held to this.) Since 2026-12-10",
              "the same write must also leave no primaryGuardians slot naming",
              "the member and no circlePhones copy of its number, so a",
              "removed guardian keeps neither."
            ],
            ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && ((!data.exists() && newData.exists() && auth.uid === $uid && newData.child('role').val() === 'guardian' && newData.child('inviteCode').isString() && root.child('invites').child(newData.child('inviteCode').val()).child('circleId').val() === $circleId && root.child('invites').child(newData.child('inviteCode').val()).child('createdAt').isNumber() && root.child('invites').child(newData.child('inviteCode').val()).child('createdAt').val() + 86400000 > now && root.child('invites').child(newData.child('inviteCode').val()).child('expiresAt').isNumber() && root.child('invites').child(newData.child('inviteCode').val()).child('expiresAt').val() > now && newData.parent().parent().child('memberCount').val() === data.parent().parent().child('memberCount').val() + 1) || (data.exists() && newData.exists() && auth.uid === $uid && newData.child('role').val() === data.child('role').val()) || (data.exists() && !newData.exists() && ((auth.uid === $uid && data.parent().parent().child('ownerUid').val() !== auth.uid) || (auth.uid !== $uid && data.parent().parent().child('ownerUid').val() === auth.uid)) && newData.parent().parent().child('memberCount').val() === data.parent().parent().child('memberCount').val() - 1 && !newData.parent().parent().parent().parent().child('deviceViewers').child(data.parent().parent().child('bandId').val()).child($uid).child($circleId).exists() && newData.parent().parent().child('primaryGuardians').child('0').val() !== $uid && newData.parent().parent().child('primaryGuardians').child('1').val() !== $uid && newData.parent().parent().child('primaryGuardians').child('2').val() !== $uid && !newData.parent().parent().parent().parent().child('circlePhones').child($circleId).child($uid).exists()))",
            ".validate": "newData.hasChildren(['role','joinedAt']) && (data.exists() || $uid === auth.uid)",
            "role": {
              ".validate": "newData.val() === 'wearer' || newData.val() === 'guardian'"
            },
            "joinedAt": {
              ".validate": "newData.isNumber() && newData.val() <= now"
            },
            "inviteCode": {
              ".validate": "newData.isString() && newData.val().matches(/^[A-Z2-9]{8}$/)"
            },
            "name": {
              ".validate": "newData.isString() && newData.val().length <= 100"
            },
            "photoUrl": {
              ".validate": "newData.isString() && newData.val().length <= 512 && newData.val().beginsWith('https://')"
            },
            "displayName": {
              "//": [
                "The member's own display name (2026-12-12), the copy of",
                "users/{uid}/displayName its Circle reads. Written only by the",
                "member: the record's .write lets nobody else change it."
              ],
              ".validate": "newData.isString() && newData.val().length >= 1 && newData.val().length <= 20 && !newData.val().beginsWith(' ') && !newData.val().endsWith(' ') && !newData.val().contains('\\n') && !newData.val().contains('\\r') && !newData.val().contains('\\t')"
            },
            "$other": {
              ".validate": false
            }
          }
        },
        "primaryGuardians": {
          "//": [
            "Up to three primary guardians (2026-12-10): fixed slots 0, 1 and",
            "2, each a guardian member's uid, no two alike, so the cap is the",
            "structure (rules cannot count children). Only the owner writes",
            "a slot; a guardian may delete the slot that names it (stepping",
            "down, and leaving). Members read them with the Circle, which is",
            "how a guardian's phone learns its tier."
          ],
          "$slot": {
            ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && (root.child('circles').child($circleId).child('ownerUid').val() === auth.uid || (!newData.exists() && data.val() === auth.uid))",
            ".validate": "($slot === '0' || $slot === '1' || $slot === '2') && newData.isString() && newData.parent().parent().child('members').child(newData.val()).child('role').val() === 'guardian' && ($slot === '0' || newData.parent().child('0').val() !== newData.val()) && ($slot === '1' || newData.parent().child('1').val() !== newData.val()) && ($slot === '2' || newData.parent().child('2').val() !== newData.val())"
          }
        },
        "$other": {
          "//": "No name since 2026-12-10, and nothing else unlisted.",
          ".validate": false
        }
      }
    },
    "userCircles": {
      "//": [
        "Each account's own list of the Circles it is in. Written by the",
        "account itself while it is a member (in the same write or already),",
        "and removed by it or by the Circle's owner."
      ],
      "$uid": {
        ".read": "auth != null && auth.uid === $uid",
        "$circleId": {
          ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && ((auth.uid === $uid && (!newData.exists() || newData.parent().parent().parent().child('circles').child($circleId).child('members').child($uid).exists())) || (!newData.exists() && root.child('circles').child($circleId).child('ownerUid').val() === auth.uid))",
          ".validate": "newData.val() === true"
        }
      }
    },
    "circlePhones": {
      "//": [
        "circlePhones/{circle}/{guardian} = the guardian's mobile number,",
        "shared with that Circle's wearer only (2026-12-10). Not under",
        "circles/: members read the whole Circle node, and a read grant",
        "cannot be taken back lower down. The owner reads the Circle's",
        "numbers; each guardian reads and writes only its own, while it is",
        "a guardian member (in the same write or already, so a join can",
        "carry it). Deleted by the guardian or the owner; the owner deletes",
        "the whole node with the Circle. Leaving or removal must delete it",
        "(see circles/members)."
      ],
      "$circleId": {
        ".read": "auth != null && root.child('circles').child($circleId).child('ownerUid').val() === auth.uid",
        ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && !newData.exists() && root.child('circles').child($circleId).child('ownerUid').val() === auth.uid",
        "$uid": {
          ".read": "auth != null && auth.uid === $uid",
          ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && ((auth.uid === $uid && (!newData.exists() || newData.parent().parent().parent().child('circles').child($circleId).child('members').child($uid).child('role').val() === 'guardian')) || (!newData.exists() && root.child('circles').child($circleId).child('ownerUid').val() === auth.uid))",
          ".validate": "newData.isString() && newData.val().matches(/^\\+639[0-9]{9}$/)"
        }
      }
    },
    "invites": {
      "//": [
        "Code -> Circle. Eight characters from A-Z and 2-9 (32^8, about",
        "10^12), because RTDB has no rate limiting and a guessed code gives a",
        "stranger a wearer's location. Any signed-in account may read ONE",
        "code (to redeem it); nobody can list them. Only the Circle's owner",
        "creates one, for that Circle and its current band; the creator or",
        "the owner deletes it (revoke). A join needs BOTH times live: under",
        "24 hours since its SERVER createdAt (so a phone's clock cannot",
        "extend it) and expiresAt, which the phone writes (at most now + 25 h),",
        "still ahead of the server's now. Whichever expires first wins."
      ],
      "$code": {
        ".read": "auth != null",
        ".write": "auth != null && ((!data.exists() && newData.child('createdBy').val() === auth.uid && newData.child('circleId').isString() && root.child('circles').child(newData.child('circleId').val()).child('ownerUid').val() === auth.uid && root.child('circles').child(newData.child('circleId').val()).child('bandId').val() === newData.child('bandId').val()) || (data.exists() && !newData.exists() && (data.child('createdBy').val() === auth.uid || root.child('circles').child(data.child('circleId').val()).child('ownerUid').val() === auth.uid)))",
        ".validate": "$code.matches(/^[A-Z2-9]{8}$/) && newData.hasChildren(['circleId','bandId','createdBy','createdAt','expiresAt']) && newData.child('circleId').val() === newData.child('bandId').val()",
        "circleId": {
          ".validate": "newData.isString()"
        },
        "bandId": {
          ".validate": "newData.isString()"
        },
        "createdBy": {
          ".validate": "newData.isString()"
        },
        "createdAt": {
          ".validate": "newData.isNumber() && newData.val() === now"
        },
        "expiresAt": {
          ".validate": "newData.isNumber() && newData.val() <= now + 90000000"
        },
        "$other": {
          ".validate": false
        }
      }
    },
    "deviceViewers": {
      "//": [
        "deviceViewers/{band}/{guardian}/{circle} = true: this guardian may",
        "read this band because of this Circle. One entry per Circle, so",
        "leaving one of two Circles of the same wearer keeps the other's",
        "access. Written by the guardian (when it joins) or the Circle's",
        "owner (when it moves the Circle to a new band), and only while the",
        "guardian is a member of a Circle whose band this is. Removed by the",
        "guardian, the Circle's owner or the band's owner. A member cannot",
        "leave without removing it (see circles/members)."
      ],
      "$deviceId": {
        ".read": "auth != null && root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid",
        "$uid": {
          ".read": "auth != null && auth.uid === $uid",
          "$circleId": {
            ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && ((newData.exists() && (auth.uid === $uid || newData.parent().parent().parent().parent().child('circles').child($circleId).child('ownerUid').val() === auth.uid) && newData.parent().parent().parent().parent().child('circles').child($circleId).child('members').child($uid).exists() && newData.parent().parent().parent().parent().child('circles').child($circleId).child('bandId').val() === $deviceId) || (!newData.exists() && (auth.uid === $uid || root.child('circles').child($circleId).child('ownerUid').val() === auth.uid || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid)))",
            ".validate": "newData.val() === true"
          }
        }
      }
    },
    "shares": {
      "//": [
        "A band's live incident page (feature/web-share, 2026-12-12), read by",
        "the static page at /live#<token> with no sign-in. No .read or .write",
        "here, so the tokens can never be listed: a reader must already hold",
        "one. Holds only what the page shows: the wearer's first name, the",
        "status, times, the position, the battery and a trail of at most 60",
        "points. No device id, uid, email, phone or Circle.",
        "",
        "Readable by anyone holding the token, but only while updatedAt is",
        "under 2 hours old (the server's clock, not the band's): an expired",
        "share and an absent one read the same, as a refusal. Written only by",
        "the band whose devices/{band}/shareToken is this token, signed in",
        "anonymously as itself; it may overwrite or delete it. Every write",
        "sets updatedAt to the server's now. An ENDED share may hold no",
        "position at all, so a location is never readable outside an active",
        "incident. Nobody else may write it, the band's owner included",
        "(rules cannot map a token back to its band): Delete account removes",
        "shareToken instead, and the leftover node turns unreadable within",
        "2 hours. docs/database-rules.md section 18, docs/web-share.md."
      ],
      "$token": {
        ".read": "data.child('updatedAt').val() > now - 7200000",
        ".write": "auth != null && auth.token.firebase.sign_in_provider === 'anonymous' && root.child('devices').child(auth.uid).child('shareToken').val() === $token",
        ".validate": "$token.matches(/^[A-Za-z0-9_-]{22}$/) && newData.hasChildren(['schemaVersion','status','startedAt','updatedAt']) && (newData.child('status').val() === 'ACTIVE' || !(newData.hasChild('lat') || newData.hasChild('lng') || newData.hasChild('accuracyMeters') || newData.hasChild('locatedAt') || newData.hasChild('trail')))",
        "schemaVersion": {
          ".validate": "newData.val() === '1.0'"
        },
        "status": {
          ".validate": "newData.val() === 'ACTIVE' || newData.val() === 'ENDED'"
        },
        "name": {
          "//": "The band's copy's wearerName: a first name, at most 40 characters, as the panic SMS uses.",
          ".validate": "newData.isString() && newData.val().length > 0 && newData.val().length <= 40"
        },
        "startedAt": {
          ".validate": "newData.isNumber() && newData.val() <= now"
        },
        "updatedAt": {
          ".validate": "newData.val() === now"
        },
        "endedAt": {
          ".validate": "newData.isNumber() && newData.val() <= now"
        },
        "locatedAt": {
          ".validate": "newData.isNumber() && newData.val() <= now"
        },
        "lat": {
          ".validate": "newData.isNumber() && newData.val() >= -90 && newData.val() <= 90"
        },
        "lng": {
          ".validate": "newData.isNumber() && newData.val() >= -180 && newData.val() <= 180"
        },
        "accuracyMeters": {
          ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100000"
        },
        "battery": {
          ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
        },
        "sequenceId": {
          ".validate": "newData.isNumber() && newData.val() >= 0"
        },
        "trail": {
          "//": "A ring of 60 slots, keyed sequenceId % 60, so a retried write lands on the same slot.",
          "$i": {
            ".validate": "$i.matches(/^([0-9]|[1-5][0-9])$/) && newData.hasChildren(['lat','lng','t'])",
            "lat": {
              ".validate": "newData.isNumber() && newData.val() >= -90 && newData.val() <= 90"
            },
            "lng": {
              ".validate": "newData.isNumber() && newData.val() >= -180 && newData.val() <= 180"
            },
            "t": {
              ".validate": "newData.isNumber() && newData.val() <= now"
            },
            "$other": {
              ".validate": false
            }
          }
        },
        "$other": {
          ".validate": false
        }
      }
    }
  }
}
