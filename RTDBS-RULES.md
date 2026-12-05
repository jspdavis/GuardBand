{
  "//": [
    "GuardBand Realtime Database Security Rules.",
    "",
    "DEPLOYED 2026-11-04 (Jul), as the file stood then. Later changes have",
    "no recorded publish: docs/database-rules.md sections 10 and 11.",
    "",
    "This file, with every '//' key stripped, is meant to BE the live",
    "ruleset. The Console rejects the '//' keys, so strip them before",
    "pasting (docs/database-rules.md section 7 has a one-line command).",
    "Change the rules HERE first, then paste the whole stripped file over",
    "the Console's and publish, so this file and the Console never drift.",
    "",
    "Every database path the app and the mock sender use, and who may read",
    "or write it, is the inventory in docs/database-rules.md section 2.",
    "",
    "Project guardband-aae65, asia-southeast1, Spark plan.",
    "Related: CLAUDE.md, docs/privacy-and-consent.md, SCHEMA.md (the devices",
    "payload contract, which is authoritative for that shape)."
  ],
  "// How the 2026-10-11 deploy was done": [
    "The rules live before that date were read out of the Console and merged",
    "with this file rather than pasted over:",
    "- users/: taken from here wholesale. Live had owner-only access and no",
    "  validation at all.",
    "- devices/: live was identical to the block here, MINUS the '.read' on",
    "  history itself, which is why the Alert tab and the mock sender were",
    "  getting 401 on every history read. That one line was added.",
    "- password_resets, phone_index, email_index: their rules were removed",
    "  (password_resets was world-readable and world-writable). Removing a",
    "  rule does not remove data, so the whole database was exported and the",
    "  three nodes then deleted in the Data tab, also on 2026-10-11.",
    "",
    "Before publishing, every test below was run against these rules in the",
    "local Database Emulator under a demo- project id (never the real one), and",
    "after publishing the history read was re-checked against the real",
    "database: 401 before, 200 after. The project has no emulator suite of its",
    "own, so the Playground list is still the test suite to run after any",
    "change."
  ],
  "// Rules Playground tests": [
    "The list lives in docs/database-rules.md section 5, one place only, so",
    "it cannot drift from a copy here. Console -> Realtime Database -> Rules",
    "-> Playground; run every test there before publishing. Tests 1 to 9",
    "are the nine that used to be listed here, unchanged."
  ],
  "// Why consent is not required here": [
    "It is tempting to add",
    "  users/$uid/.validate: newData.hasChildren(['consent'])",
    "so a profile can never exist without one. It is NOT added, because a",
    "legitimate path writes a profile with no consent child:",
    "ProfileProvisioning.ensureProfile calls saveProfile (name + email only)",
    "on any sign-in where users/{uid} is confirmed absent. That rule would",
    "fail those writes and leave the user with no profile at all.",
    "",
    "Options are written up in docs/privacy-and-consent.md. Decide there",
    "first; do not add the rule as a quick fix."
  ],
  "// devices": [
    "DECIDED (Jul, 2026-11-04): Option A+, which is already live.",
    "Options A, A+, B and C, what each breaks, and the full text of each",
    "devices block are in docs/database-rules.md section 4. Switching",
    "options means replacing the whole \"devices\" block with that one.",
    "",
    "A+ keeps reads and writes open, as deployed, with one change: a",
    "history entry can be CREATED but never overwritten or deleted, its",
    "key must be a whole number, and it gets the same field checks as",
    "latest. latest, command and status are exactly as deployed.",
    "",
    "It is still world-readable AND world-writable: '.read': true and",
    "'.write' open on the wearer's coordinates. That is not an oversight,",
    "it is what the current design needs - the debug mock sender PUTs here",
    "unauthenticated over REST, as the band's firmware will, and Track and",
    "Alert history read it. There is one shared device id (guardband-001)",
    "because nothing pairs a band to an account yet.",
    "",
    "Closing it needs pairing: a device id per account, an auth token for the",
    "band, and AlertSender taught to send ?auth=. That is a separate piece of",
    "work, and tightening the rules without it breaks both ends.",
    "",
    "BAND IDENTITY (2026-11-02, docs/device-pairing.md section 2): a band",
    "signs in as a Firebase anonymous user, and that uid is its own band id.",
    "So latest and history are writable by anyone ONLY under guardband-001,",
    "the shared band the app and the demo still use; under every other id",
    "only the band whose uid it is may write (auth.uid == $deviceId). The",
    "firmware and the mock sender send ?auth= either way. Reads stay open.",
    "",
    "Until then the Privacy Notice says plainly that this data is open."
  ],
  "rules": {
    "users": {
      "$uid": {
        "//": [
          "Owner-only, and that single .write is also what lets the owner DELETE",
          "their whole record: a removal is a write of null at this path.",
          "RTDB does not evaluate .validate rules when newData is null, so none",
          "of the validators below block Delete account. Re-test that in the",
          "Playground after any edit here (test 2 in the list at the top).",
          "",
          "There is deliberately NO rule requiring a consent child. See the",
          "'Why consent is not required here' note at the top of this file."
        ],
        ".read": "auth != null && auth.uid == $uid",
        ".write": "auth != null && auth.uid == $uid",
        "name": {
          ".read": "auth != null && (auth.uid == $uid || root.child('wearer_watchers').child($uid).child(auth.uid).exists() || (root.child('user_peers').child($uid).child(auth.uid).isString() && root.child('circles').child(root.child('user_peers').child($uid).child(auth.uid).val()).child('members').child($uid).exists() && root.child('circles').child(root.child('user_peers').child($uid).child(auth.uid).val()).child('members').child(auth.uid).exists()))",
          ".validate": "newData.isString() && newData.val().length <= 100"
        },
        "email": {
          ".validate": "newData.isString() && newData.val().length <= 254"
        },
        "photoUrl": {
          ".read": "auth != null && (auth.uid == $uid || root.child('wearer_watchers').child($uid).child(auth.uid).exists() || (root.child('user_peers').child($uid).child(auth.uid).isString() && root.child('circles').child(root.child('user_peers').child($uid).child(auth.uid).val()).child('members').child($uid).exists() && root.child('circles').child(root.child('user_peers').child($uid).child(auth.uid).val()).child('members').child(auth.uid).exists()))",
          ".validate": "!newData.exists() || (newData.isString() && newData.val().length <= 512)"
        },
        "bands": {
          ".read": "auth != null && (auth.uid == $uid || root.child('wearer_watchers').child($uid).child(auth.uid).exists() || (root.child('user_peers').child($uid).child(auth.uid).isString() && root.child('circles').child(root.child('user_peers').child($uid).child(auth.uid).val()).child('members').child($uid).exists() && root.child('circles').child(root.child('user_peers').child($uid).child(auth.uid).val()).child('members').child(auth.uid).exists()))",
          "$deviceId": {
            ".validate": "newData.val() === 'wearer'"
          }
        },
        "emergency_contacts": {
          "$contactId": {
            "//": [
              "Counts cannot be enforced here: RTDB rules cannot count",
              "children, so InputValidator.MIN_CONTACTS (1) stays the repository's",
              "job (there is no upper cap). These rules only police the",
              "shape of one contact."
            ],
            ".write": "auth != null && auth.uid == $uid",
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
            "Written once, by UserProfileRepository.finalizeSignUp, in the same",
            "atomic updateChildren as the profile and the contacts - so a",
            "profile cannot exist without a consent record on that path.",
            "",
            "All three children are required together. A partial write would",
            "leave a record that cannot say what was agreed to, or when."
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
              "cannot date its consent into the future; not bounded below,",
              "because a legitimate record written moments ago and one",
              "written last year are both valid."
            ],
            ".validate": "newData.isNumber() && newData.val() <= now"
          },
          "version": {
            "//": [
              "A STRING, matching UserProfileRepository.CONSENT_VERSION,",
              "which is \"1.3\" today. A string rather than a number so that",
              "\"1.10\" can follow \"1.9\" instead of sorting before it.",
              "",
              "The pattern is deliberately loose about the digits: pinning it",
              "to the current version would reject every older record on any",
              "future write, and existing records keep the version they were",
              "actually given."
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
      "$deviceId": {
        "latest": {
          ".read": "$deviceId === 'guardband-001' || (auth != null && (auth.uid === $deviceId || root.child('device_owners').child($deviceId).val() === auth.uid || (root.child('device_owners').child($deviceId).isString() && (root.child('wearer_watchers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).exists() || (root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).isString() && root.child('circles').child(root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).val()).child('members').child(root.child('device_owners').child($deviceId).val()).exists() && root.child('circles').child(root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).val()).child('members').child(auth.uid).exists())))))",
          ".write": "$deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId)",
          ".validate": "newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
          "type": {
            ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
          },
          "sequenceId": {
            ".validate": "newData.isNumber()"
          },
          "battery": {
            "percent": {
              ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
            },
            "isCharging": {
              ".validate": "newData.isBoolean()"
            }
          }
        },
        "history": {
          "//": [
            "The .read HERE, on history itself, is load-bearing. A .read on",
            "$sequenceId alone grants each entry but never the list: RTDB",
            "permission on a child does not grant a read of its parent. The",
            "Alert tab queries history (orderByKey().limitToLast) and the mock",
            "sender reads history.json?shallow=true for its next sequence id;",
            "without this line both got 401 Permission denied. It exposes",
            "nothing new, since every entry is already readable one by one.",
            "Writes stay per entry, so each one is still validated."
          ],
          ".read": "$deviceId === 'guardband-001' || (auth != null && (auth.uid === $deviceId || root.child('device_owners').child($deviceId).val() === auth.uid || (root.child('device_owners').child($deviceId).isString() && (root.child('wearer_watchers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).exists() || (root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).isString() && root.child('circles').child(root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).val()).child('members').child(root.child('device_owners').child($deviceId).val()).exists() && root.child('circles').child(root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).val()).child('members').child(auth.uid).exists())))))",
          "$sequenceId": {
            "//": [
              "Append-only (Option A+): '!data.exists()' lets a new entry be",
              "written and refuses an overwrite or a delete, which would",
              "otherwise let anyone erase a panic. SCHEMA.md already calls",
              "history append-only, and the mock sender consumes each id once.",
              "The Console bypasses rules, so a human can still clear it.",
              "",
              "The key must be a whole number: the app orders by key and",
              "relies on integer-like keys (CLAUDE.md, 'Alert data'). The",
              "field checks are latest's, which every valid payload already",
              "passes there.",
              "",
              "Who may add one is latest's rule: anyone under guardband-001,",
              "only the band itself under any other id."
            ],
            ".read": "$deviceId === 'guardband-001' || (auth != null && (auth.uid === $deviceId || root.child('device_owners').child($deviceId).val() === auth.uid || (root.child('device_owners').child($deviceId).isString() && (root.child('wearer_watchers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).exists() || (root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).isString() && root.child('circles').child(root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).val()).child('members').child(root.child('device_owners').child($deviceId).val()).exists() && root.child('circles').child(root.child('user_peers').child(root.child('device_owners').child($deviceId).val()).child(auth.uid).val()).child('members').child(auth.uid).exists())))))",
            ".write": "!data.exists() && ($deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId))",
            ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
            "type": {
              ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
            },
            "sequenceId": {
              ".validate": "newData.isNumber()"
            },
            "battery": {
              "percent": {
                ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
              },
              "isCharging": {
                ".validate": "newData.isBoolean()"
              }
            }
          }
        },
        "command": {
          ".read": true,
          ".write": true,
          "led": {
            ".validate": "newData.isBoolean()"
          }
        },
        "status": {
          ".read": true,
          ".write": true,
          "led": {
            ".validate": "newData.isBoolean()"
          },
          "online": {
            ".validate": "newData.isBoolean()"
          },
          "lastUpdate": {
            ".validate": "newData.isNumber()"
          }
        }
      }
    },
    "invite_codes": {
      "//": [
        "A code is created by the wearer it names, and only they may change or",
        "delete it. Any signed-in account may read one code (to redeem it).",
        "Several watchers may redeem it until expires_at."
      ],
      "$code": {
        ".read":  "auth != null",
        ".write": "auth != null && ((!data.exists() && newData.child('wearer_uid').val() === auth.uid) || (data.child('wearer_uid').val() === auth.uid && (!newData.exists() || newData.child('wearer_uid').val() === auth.uid)))"
      }
    },
    "wearer_watchers": {
      "//": [
        "The value of a link is the invite code that made it: a watcher can add",
        "only itself, with an unexpired code of that wearer's. Either side may",
        "remove the link. Links stored as 'true' before 2026-12-05 still count."
      ],
      "$wearer_uid": {
        "$watcher_uid": {
          ".read":  "auth != null && (auth.uid == $wearer_uid || auth.uid == $watcher_uid)",
          ".write": "auth != null && ((!newData.exists() && (auth.uid == $watcher_uid || auth.uid == $wearer_uid)) || (auth.uid == $watcher_uid && auth.uid != $wearer_uid && newData.isString() && root.child('invite_codes').child(newData.val()).child('wearer_uid').val() === $wearer_uid && root.child('invite_codes').child(newData.val()).child('expires_at').val() > now))"
        }
      }
    },
    "watcher_wearers": {
      "//": [
        "Only the watcher reads their own list. An entry can only be written",
        "while the matching wearer_watchers link exists (or is being written",
        "in the same update); either side may remove it."
      ],
      "$watcher_uid": {
        ".read":  "auth != null && auth.uid == $watcher_uid",
        "$wearer_uid": {
          ".write": "auth != null && (auth.uid == $watcher_uid || auth.uid == $wearer_uid) && (!newData.exists() || newData.parent().parent().parent().child('wearer_watchers').child($wearer_uid).child($watcher_uid).exists())"
        }
      }
    },
    "device_owners": {
      "//": [
        "Maps each claimed non-demo deviceId to its wearer uid so devices/{id}",
        "read rules can verify watchers and Circle co-members."
      ],
      "$deviceId": {
        ".read": "auth != null",
        ".write": "auth != null && (!data.exists() || data.val() === auth.uid) && (!newData.exists() || newData.val() === auth.uid)"
      }
    },
    "circles": {
      "//": [
        "Life360-style Circles. Only current members may read a Circle.",
        "Only the owner/admin may rename, regenerate codes, or remove members.",
        "Joining requires the Circle's own current, unexpired code, and a",
        "member can only be added by itself (docs/database-rules.md 11)."
      ],
      "$circleId": {
        ".read": "auth != null && data.child('members').child(auth.uid).exists()",
        ".write": "auth != null && ((!data.exists() && newData.child('owner_uid').val() === auth.uid && newData.child('members').child(auth.uid).child('role').val() === 'admin') || (!newData.exists() && data.child('owner_uid').val() === auth.uid))",
        "name": {
          ".write": "auth != null && data.parent().child('owner_uid').val() === auth.uid",
          ".validate": "newData.isString() && newData.val().length > 0 && newData.val().length <= 60"
        },
        "owner_uid": {
          ".write": "auth != null && data.val() === auth.uid",
          ".validate": "newData.isString() && newData.val().length > 0"
        },
        "invite_code": {
          ".write": "auth != null && data.parent().child('owner_uid').val() === auth.uid",
          ".validate": "newData.isString() && newData.val().length === 6"
        },
        "invite_expires_at": {
          ".write": "auth != null && data.parent().child('owner_uid').val() === auth.uid",
          ".validate": "newData.isNumber()"
        },
        "created_at": {
          ".validate": "newData.isNumber() && newData.val() <= now"
        },
        "members": {
          "$uid": {
            ".validate": "data.exists() || $uid === auth.uid",
            ".write": "auth != null && ((!data.exists() && auth.uid === $uid && newData.child('role').val() === 'member' && newData.child('invite_code').isString() && root.child('circle_invites').child(newData.child('invite_code').val()).child('circle_id').val() === $circleId && root.child('circle_invites').child(newData.child('invite_code').val()).child('expires_at').val() > now && root.child('circles').child($circleId).child('invite_code').val() === newData.child('invite_code').val() && root.child('circles').child($circleId).child('invite_expires_at').val() > now) || (data.exists() && data.parent().parent().child('owner_uid').val() === auth.uid) || (auth.uid === $uid && !newData.exists()))"
          }
        }
      }
    },
    "user_circles": {
      "//": [
        "Each user's own index of Circle IDs they belong to. Owner-readable;",
        "writable by the user (join/leave) or the Circle owner (on remove)."
      ],
      "$uid": {
        ".read": "auth != null && auth.uid === $uid",
        "$circleId": {
          ".write": "auth != null && (auth.uid === $uid || root.child('circles').child($circleId).child('owner_uid').val() === auth.uid)"
        }
      }
    },
    "circle_invites": {
      "//": [
        "Lookup table from 6-char invite code to Circle ID and expiry.",
        "Individual codes are readable by signed-in users (no root listing).",
        "Create-only by the Circle's owner; deletable by creator or owner."
      ],
      "$code": {
        ".read": "auth != null",
        ".write": "auth != null && ((!data.exists() && newData.child('created_by').val() === auth.uid && newData.parent().parent().child('circles').child(newData.child('circle_id').val()).child('owner_uid').val() === auth.uid) || (data.exists() && !newData.exists() && (data.child('created_by').val() === auth.uid || root.child('circles').child(data.child('circle_id').val()).child('owner_uid').val() === auth.uid)))"
      }
    },
    "user_peers": {
      "//": [
        "Maps pairs of users who share a Circle to that circleId so rules on",
        "users/$uid/name|photoUrl|bands and devices/$deviceId can verify active",
        "co-membership without exposing private user fields."
      ],
      "$uid": {
        "$peerUid": {
          ".read": "auth != null && (auth.uid === $uid || auth.uid === $peerUid)",
          ".write": "auth != null && (auth.uid === $uid || auth.uid === $peerUid) && (!newData.exists() || (newData.isString() && root.child('circles').child(newData.val()).child('members').child($uid).exists() && root.child('circles').child(newData.val()).child('members').child($peerUid).exists()))"
        }
      }
    }
  }
}
