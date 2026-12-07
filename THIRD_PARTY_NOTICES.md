# Third-party notices

## Baritone

PotatoCraft Fabric bundles the Baritone Fabric library as a nested mod.

- Project: https://github.com/cabaletta/baritone
- Release: v1.20.0
- Minecraft target: 26.3
- Artifact: baritone-unoptimized-fabric-1.20.0.jar
- SHA-256: 7836a235f37339897425ec303b5c0d7f3cf9d99dbdaa1952240b5099aafd8776
- License: GNU Lesser General Public License v3.0 or later (LGPL-3.0-or-later)
- Corresponding source: https://github.com/cabaletta/baritone/tree/25111daedf1d59e6a8dfb5a3e61885cdb8d953df

The unoptimized artifact is used because PotatoCraft's compatibility mixins target Baritone implementation classes in addition to its public API. Baritone's API release obfuscates those internal classes. The unoptimized release preserves their names so the mixins can resolve them. This increases the bundled dependency slightly and retains its original internal symbols.

Baritone is an independent third-party project and is not authored by PotatoCraft. Its source and license are available at the links above. The Baritone dependency is pinned and checksum-verified by the Fabric build.
