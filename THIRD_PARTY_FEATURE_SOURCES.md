# Third-Party Feature Sources

This project includes small, source-attributed implementations inspired by
`qiin2333/moonlight-vplus`:

- Repository: https://github.com/qiin2333/moonlight-vplus
- Referenced files:
  - `app/src/main/java/com/limelight/nvstream/StreamConfiguration.kt`
  - `app/src/main/java/com/limelight/nvstream/NvConnection.kt`
  - `app/src/main/java/com/limelight/nvstream/http/NvHTTP.kt`
  - `app/src/main/java/com/limelight/BitrateCardController.kt`

Implemented locally:

- Sunshine launch query extensions for VDD, display selection, custom display
  modes, and host-side resolution scale.
- Runtime bitrate adjustment through the host `bitrate` endpoint.
- Resume-current-session behavior hook for switching apps without forcing a
  quit/relaunch.

The local code is written against this repository's Java/Kotlin architecture and
is not a verbatim copy of the upstream implementation.

## Bundled components

### EasyTier

- License: LGPL-3.0 (https://github.com/EasyTier/EasyTier, `LICENSE`)
- Built into `libheokami_easytier.so` by `native/easytier-bridge/build.sh`
- Source used: our fork https://github.com/Ainierheokami/EasyTier, branch
  `heokami/v2.6.4` = upstream tag `v2.6.4` plus our changes as separate commits
  (larger smoltcp UDP buffers for port forwarding without TUN; our peer info sent
  again when a direct peer is added, so other nodes relearn us after an outage;
  an option to leave direct connections much slower than the relay). The exact commit
  is `EASYTIER_COMMIT` in `build.sh`.
- The JNI bridge in `native/easytier-bridge` is LGPL-3.0-only. Together with the
  fork's source and `build.sh`, it is everything needed to rebuild the library
  with a modified EasyTier.
