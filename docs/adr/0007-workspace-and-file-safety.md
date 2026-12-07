# ADR-0007: Workspace and File Safety

- Status: Accepted / P0 Gate (path API verified; interactive scan remains manual); full file safety belongs to P3
- Date: 2026-12-07
- Related roadmap: P0, P3, P5
- Related ADRs: 0001, 0009, 0010, 0011

## Context

DataBench modifies datapack files inside the user's world. Incorrect file paths, overwriting
external modifications, partial writes, symlink escapes, or failed Reload operations can all cause
user-data loss.

Minecraft 26.1 changes the world-storage structure. Therefore, the current world directory must not
be constructed manually based on old-version path conventions. The workspace root must be obtained
through the actual API for the current game version.

## Decision

### Workspace Scope

- The MVP opens only the current Integrated Server's world datapack directory.
- Use the Minecraft/Integrated Server/LevelStorage API to obtain the datapack directory.
- Do not construct the path manually from the world name.
- Regular directory-based datapacks are readable and writable.
- ZIP datapacks are visible but read-only.
- Editing arbitrary local directories is not supported.

### Abstraction Boundary

The UI depends only on WorkspaceBackend. It does not call `Files.*` directly or construct absolute
paths.

Core models:

- `WorkspacePath`: workspace-relative path.
- `PackId`: datapack identity.
- `FileEntry`: file or directory metadata.
- `FileStamp`: version, size, mtime, and hash captured when the file is opened.
- `WriteResult`: explicit outcomes such as success, conflict, permission, path, and I/O errors.

### Path Protection

Every read/write operation performs the following checks:

1. Reject absolute paths.
2. Reject `..` path segments.
3. Normalize the relative path.
4. Confirm that the resolved path remains inside the workspace root.
5. Reject disallowed symlinks.
6. Perform necessary filesystem checks on the target file and parent directories.
7. Do not allow case differences to bypass the target platform's path policy.

Do not rely only on string `startsWith` or a single `normalize()` call.

### Saving

- Before saving, check that the current file still matches the FileStamp captured when it was
  opened.
- If it does not match, return Conflict and reject the overwrite by default.
- Create a backup before overwriting.
- Create a temporary file in the target directory.
- Flush/close after writing.
- Replace the target file with an atomic move whenever possible.
- If atomic replacement is unsupported, use a controlled fallback with a backup.
- After writing, reread or validate the target file.
- Clear the document's dirty state only after the entire operation succeeds.

### Failure Behavior

- Failure does not clear the dirty state.
- Failure does not delete the original file.
- If backup creation fails, reject the overwrite by default.
- Insufficient disk space, insufficient permissions, missing paths, and conflicts must have distinct
  error types.
- When switching worlds, the old Workspace becomes invalid; asynchronous results from the old world
  must not write into the new world.

## Alternatives

- **Construct paths and write directly with Path**: Rejected. It is difficult to guarantee path
  provenance and root restrictions, and it is vulnerable to traversal and symlink problems.
- **Use only Minecraft PackResources API**: Insufficient. Resource-reading interfaces may not
  provide writable filesystem semantics; ZIP packs especially cannot be treated as ordinary
  directories.
- **WorkspaceBackend + safe filesystem implementation (Selected)**: Decouples the UI from the file
  source and centralizes path jail, conflict detection, backups, and atomic writes in one
  implementation.

## Consequences

- The file tree and editor cannot access the disk directly.
- Regular directory-based packs and ZIP packs have different capabilities.
- Each open file must retain its FileStamp.
- Saving is more complex than a direct `writeText`, but data safety becomes testable.
- A future remote workspace can implement another Backend, but remote permissions still require
  separate design.

## P0 Result

The datapack root is obtained from the running Integrated Server, not from a constructed world
path:

```kotlin
server.getWorldPath(LevelResource.DATAPACK_DIR)
```

`LevelResource.DATAPACK_DIR` has id `datapacks`. On the client, `Minecraft.getSingleplayerServer()`
returns the current `IntegratedServer`; the server exposes `getWorldPath`, and
`Minecraft.getLevelSource().getWorldDirValidator()` supplies the same `DirectoryValidator` used by
the vanilla pack discovery code.

Pack discovery uses:

```kotlin
FolderRepositorySource.discoverPacks(root, validator) { path, supplier ->
    // PathPackResources.PathResourcesSupplier  -> directory pack
    // FilePackResources.FileResourcesSupplier  -> zip pack
}
```

`server.getPackRepository().getAvailablePacks()` exposes the current world's available packs. The
probe opens each pack with `Pack.open()` and closes it through `use {}`; `PackResources` is
`AutoCloseable`. The current root is stored only for the lifetime of the probe and is invalidated on
screen close and on Loader disconnect events.

Verified constraints:

- Do not build `saves/<name>/datapacks` or any other path from the world name.
- ZIP packs are visible through `FilePackResources.FileResourcesSupplier` and remain read-only.
- The workspace must be invalidated when the world is left; asynchronous results from the previous
  server must not be applied to a new world.
- Symlink and traversal protection still belongs to P3's safe filesystem layer; the P0 probe only
  establishes the path provenance.

## Verification

P0-05 verifies the source of the datapack root directory. P3 must cover traversal, symlinks,
external modifications, interrupted atomic writes, backup restoration, and ZIP read-only behavior.
P5 must verify world switching and Reload failure. The interactive pack scan requires an integrated
world and remains a manual check.
