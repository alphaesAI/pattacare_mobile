# Research: patient sign-in with Medplum

- **Date:** 13 December 2026
- **Read:** Medplum's official documentation and the Medplum server source code on GitHub (`main` branch)
- **Used for:** [decision 0004](../decisions/0004-patient-sign-in-with-medplum-accounts.md)

## Findings

| Question | Finding | Source |
| --- | --- | --- |
| Can a Patient have a login? | Yes. `POST /admin/projects/:projectId/invite` with `resourceType: "Patient"` creates a User and a ProjectMembership for that patient. | [Invite API](https://www.medplum.com/docs/api/project-admin/invite), [User management guide](https://www.medplum.com/docs/auth/user-management-guide) |
| Can our backend set the password? | Yes. The invite accepts `password`, and `sendEmail: false` stops Medplum emailing. Without a password, Medplum stores a random one. | [invite.ts](https://github.com/medplum/medplum/blob/main/packages/server/src/admin/invite.ts) |
| Is an email needed? | For the invite, `email` or `externalId` is required. For **password login**, `email` is required: `/auth/login` finds the user by email. `externalId` is for external identity providers. | [login.ts](https://github.com/medplum/medplum/blob/main/packages/server/src/auth/login.ts), [invite.ts](https://github.com/medplum/medplum/blob/main/packages/server/src/admin/invite.ts) |
| Project or server scoped? | Patients should be **project-scoped**, which is the default for patients. Project-scoped logins pass `projectId` when signing in. | [Project vs server scoped users](https://www.medplum.com/docs/user-management/project-vs-server-scoped-users), [Reset password API](https://www.medplum.com/docs/api/auth/resetpassword) |
| How does sign-in work? | `POST /auth/login` with `email`, `password`, `projectId`, `clientId`, `scope` and a PKCE `codeChallenge`. The returned code is exchanged at `POST /oauth2/token` (`grant_type=authorization_code`, `code_verifier`). The code is single use and valid for 5 minutes. | [login.ts](https://github.com/medplum/medplum/blob/main/packages/server/src/auth/login.ts), [OAuth authorize](https://www.medplum.com/docs/api/oauth/authorize), [Token API](https://www.medplum.com/docs/api/oauth/token) |
| Token lifetimes | Access token 1 hour, refresh token 14 days by default; both can be set per ClientApplication. A refresh token is returned only when the scope includes `offline` or `offline_access`. | [Session management](https://www.medplum.com/docs/auth/session-management), [Token API](https://www.medplum.com/docs/api/oauth/token) |
| Limiting a patient to their own data | An AccessPolicy using `%patient` (for example `Observation?_compartment=%patient`), attached through the membership's `access` field. Medplum fills in `%patient` at login. | [Access policies](https://www.medplum.com/docs/access/access-policies), [Patient access](https://www.medplum.com/docs/access/patient-access) |
| Guessing protection | `/auth/login` allows 5 requests per IP per minute. **No account lock** is documented, and none is visible in the login code. | [Rate limits](https://www.medplum.com/docs/rate-limits), [login.ts](https://github.com/medplum/medplum/blob/main/packages/server/src/auth/login.ts) |
| Setting a password from a link | `POST /auth/setpassword` with the request `id`, `secret` and a password of at least 8 characters. Passwords found in breach databases are refused. Reset links last 1 hour, invite links 7 days. | [Set password API](https://www.medplum.com/docs/api/auth/setpassword) |
| Does the invite return a set-password link? | No. With `sendEmail: false`, the link is made but not returned. So the backend sets the password in the invite itself. | [invite.ts](https://github.com/medplum/medplum/blob/main/packages/server/src/admin/invite.ts) |
| Acting for a user | A backend ClientApplication with project-admin rights can send `X-Medplum-On-Behalf-Of: ProjectMembership/<id>` (with `X-Medplum: extended`). Medplum then applies that membership's access policy. | [On behalf of](https://www.medplum.com/docs/auth/on-behalf-of) |
| Ending a session | `/oauth2/logout` revokes the session's access and refresh tokens. | [Session management](https://www.medplum.com/docs/auth/session-management) |

## Not confirmed yet

To check against the real server, with approval:

- **Most important:** that the invite links the new login to the **existing** Patient record (sent as `membership.profile`) instead of creating a second Patient. If not, the backend must use another documented way to link them.
- ~~Whether an invite with `password` changes the password of an **existing** login.~~ Answered from the source on 13 December 2026: it does not. The backend uses `/admin/projects/setpassword` (step B7). Still to check: that the server's version has that endpoint.
- Whether refresh tokens are **replaced on each use** (rotation).
- That Medplum accepts the internal email format.
- How Medplum's per-IP login limit behaves when all patients sign in through one backend.
