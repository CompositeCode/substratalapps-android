# Next steps

The next ten pieces of work, in order, written down on 2026-12-18. Each lands as its own pull request; the
status column is updated as they merge.

| # | Work | Why now | Status |
|---|---|---|---|
| 1 | Land the open PRs: #3 (spec-sync fix) and #1 (help moved to the shared help center) | `main` was red every day and still had the old docs site | Done (#1, #3, #5) |
| 2 | Pin API spec `draft.36`; regenerate the screen catalog from the current specs with `scripts/gen_screen_catalog.py` | The catalog was a one-off from spec v1.4 and the pin was `draft.9` | Done (#4) |
| 3 | Match the spec on Operations: remove Android's own `OPS-*` preview | Native apps skip the web-only Console (PRODUCT-SPEC §2a); the IDs clashed || Done (#6) |
| 4 | Harden the session: keep a stored session when offline, refresh before expiry, "Session ended" state, capabilities refresh on 403 | Opening the app offline signed people out || Done (#7; deadlock fixed in #12) |
| 5 | Feature flags from `GET /platform/settings` (`client_flags`) folded into Capabilities; 501 turns a flag off | CLIENT-ARCHITECTURE §10; the endpoint exists now || Done (#9) |
| 6 | USR-03 User overview and USR-04 Sessions (revoke one, revoke all) | First Admin Core detail screen; Users rows lead nowhere yet || Done (#10) |
| 7 | ACX-01 Access tab and ACX-03 turn off/on: `If-Match`, required reason, conflict handling, 10 s Undo | The platform's core control || Done (#11; fixes in #13) |
| 8 | AUD-01/02 Audit log: list, filters, event detail | Accountability for 6 and 7 || Done (#13) |
| 9 | KEY-01..04 API keys: list, create, secret reveal (`FLAG_SECURE`, sensitive clipboard cleared after 60 s), detail, rotate, revoke | Developer milestone M2 || Done (#14) |
| 10 | ROL-01/02 Roles: list and detail | Completes Admin Core's read paths || Done (#15) |

Still waiting on people or other repos, not on code here: the `SPECS_DOCS_TOKEN` secret, the dashboard host for
App Links, a Play signing key, Firebase/FCM for `app_hub`, and the API's go-live steps (SES, Stripe).

## Found along the way

Testing items 6–10 on the emulator against a local API turned up five bugs, all fixed:

- **Deadlock on a restored session** (#12): concurrent requests waited on a refresh that needed a slot they held.
- **Empty rights after a cold-start link** (#14): a cancelled capabilities refresh was published as "loaded, no rights".
- **Rights read once** (#14): KEY-02 and ACX-01 read capabilities before they'd loaded and didn't update.
- **Undo hidden under the FAB** (#13): snackbars weren't in the Scaffold's snackbar slot.
- **Spec vs API: `disabled_reason`** (#13): SCREEN-SPECS ACX-03 calls it optional; the API requires it. The spec needs correcting.

Also noticed:

- The API now has an `operator` built-in role (`operations.*` shipped, API issue #47).
- The help center's `help/apps/android.json` still lists only the first 7 screens, because `help-status` needs `SPECS_DOCS_TOKEN`.

## Next after these

- **Help notes** for the new screens in the specs repo.
- **Step-up checked with a two-factor account.**
- **USR-03 Delete, Export and erasure**, now that step-up exists.
- **The remaining Admin Core screens:** ACX-02 Grant, ACX-04 Why?, ROL-03/04, USR-02/05.
