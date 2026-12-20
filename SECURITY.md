# Security

Toolkit runs a helper with Shizuku (shell) or root permissions, so security problems matter.

## Reporting a problem

Please use [GitHub’s private vulnerability reporting](https://github.com/Smart-Home-User/INAIR-Pod-INAIR-OS-Toolkit/security/advisories/new)
for security issues. Include the Toolkit version (Settings → About), the Pod's INAIR OS version, and
the steps to reproduce.

Don't attach full device logs, screenshots of Shizuku's settings, or anything that shows the
Shizuku auth key, pairing codes or other secrets.

## Scope

- The privileged helper accepts calls only from Toolkit's own app.
- The builds installed on the Pod are not debuggable, so an ADB session can't run code as
  Toolkit.
- Toolkit never stores the Shizuku auth key or pairing keys in settings backups.
