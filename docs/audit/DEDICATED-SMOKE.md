# Dedicated multiplayer smoke tests, 2026-12-20

Eight runs passed. Each run used a fresh world, one player and a separate dedicated server process.
All eight clients exited successfully and all servers exited with status 0 after `stop`.

| Minecraft | Client              | Dedicated server    | Edit and reconnect | Read-only account    |
|-----------|---------------------|---------------------|--------------------|----------------------|
| 26.1.2    | Fabric 0.19.5       | Fabric 0.19.5       | Pass               | Operator access only |
| 26.2      | Fabric 0.19.5       | Fabric 0.19.5       | Pass               | Operator access only |
| 26.1.2    | NeoForge 26.1.2.130 | NeoForge 26.1.2.130 | Pass               | Operator access only |
| 26.2      | NeoForge 26.2.0.88  | NeoForge 26.2.0.88  | Pass               | Operator access only |
| 26.1.2    | Fabric 0.19.5       | Paper build 74      | Pass               | Pass                 |
| 26.1.2    | NeoForge 26.1.2.130 | Paper build 74      | Pass               | Pass                 |

## Environment

The Fabric and NeoForge runs used Java 25 and development classpaths from a temporary copy of the
project. Fabric API versions were 0.155.2+26.1.2 and 0.161.0+26.2. Paper loaded the packaged
`databench-paper-26.1.2-0.1.0.jar`. A temporary client driver exercised the workbench, Console and
remote workspace API. The servers ran the unmodified adapters. Each client ran in Xvfb at 1440 ×
900, GUI scale 2, in Chinese.

EULA acceptance applied only to temporary test servers. They listened on `127.0.0.1`
with offline test accounts and no RCON, query or management service. These tests do not cover online
authentication, public networks, simultaneous players or load.

## Six read/write runs

1. Join without operator privileges. Opening DataBench shows the
   [access warning](remote-denied.png). Grant operator privileges from the server console and open
   again. Verify `READ`, `WRITE` and `RELOAD` without reconnecting.
2. Open the directory pack `smoke` and read `locked.zip`. An attempted ZIP write returns
   `READ_ONLY`. Verify the original entry still contains `say locked`.
3. In the [remote editor](remote-workbench.png), prepend a comment to
   `data/demo/function/hello.mcfunction`, invoke Save All and read the saved text back.
4. Through the remote workspace, replace `large.mcfunction` with 2,700 repetitions of
   `# 服务器测试 · αβ 🙂\r\n` followed by `say after_reload\r\n`. Verify that all 86,418 UTF-8 bytes
   survive transfer in both directions across the 24 KiB frame limit. Read the new stamp and attempt
   a write with the old stamp. Check that
   `CONFLICT` reports the current stamp and the file retains the new content.
5. Create `create.mcfunction`, rename it to `moved.mcfunction`, verify its contents and delete it.
   Confirm both paths are absent on disk.
6. Request reload and wait for acknowledgement. Type `/function demo:large` in
   [Console](remote-console.png) and press Enter. Check both the game response and the server's
   `after_reload` output to verify that the edited function executed.
7. Revoke operator privileges while the session is open. Read, write and reload fail. Restore access
   and verify the file is unchanged. Kick the player, verify the old workspace can no longer read,
   reconnect and read both saved files through a new session. Compare server files against the
   expected bytes.

## Two read-only Paper runs

Grant only `databench.read` to a non-operator. Both clients negotiated only `READ`. All packs showed
locks. Typing into the [read-only editor](remote-read-only.png)
left the text unchanged. Save All and Reload were disabled. The client rejected API write and reload
requests locally. The source file remained byte-identical and no mutation or reload audit events
appeared. Step 7 above separately tested server-side revocation with an already authorized client.

## Evidence and limits

Each read/write run produced eight matching start and result pairs by request ID and operation. Two
writes succeeded, one returned `READ_ONLY` and one returned `CONFLICT`. Create, rename, delete and
reload each succeeded once. All 96 records matched. The 24 backup files matched their expected
pre-change bytes for the two overwrites, rename and deletion in each run. Requests without `READ`
are rejected before the server decodes an operation, so those denials have no per-operation audit
entry.

Offline accounts produced profile key warnings and Xvfb lacked a standard cursor shape. On NeoForge
26.2, Kotlin for Forge 6.5.0 displayed a deprecated `logoFile`
warning that required dismissal before joining. None prevented the tests from passing.
