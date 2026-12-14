# Aura 0.9.0

Two answers to reports from the ring.

## The ring breathes by itself on HyperOS 4

- The vendor HAL can run the ring's own fade: one `setCustomLight` call carries two packed 16-bit timings (`rise<<16|hold`, `fall<<16|pause`), and flash mode 0 loops the pattern.
- Aura now sends that one call where HyperOS 4 drops the frame-by-frame breath: rise 1 200 ms, hold 300 ms, fall 1 200 ms, pause 300 ms — the same 3 s breath, without a call per frame.
- Measured on a POCO X8 Pro (Android 17): the HAL unpacked the call into those four timings, wrote `hwen`, `run=2` and `period`, and the service then refused its own scenes while the pattern ran. Aura still turns the ring off at the end of the configured duration.
- HyperOS 3 keeps the frame-by-frame breath. Nothing changes on a phone where the frames still apply.

## A rooted ROM without `miui.lights`

- A ported OEM ROM or an AOSP/GSI build can keep the AW21024 ring driver while losing the HyperOS service Aura talks to. On such a phone, with root, Aura now writes the driver's sysfs nodes directly: `hwen`, `brightness`, `rgbcolor`, `gradient`, `period`, `repeat`, `effect` and `run`.
- The fallback is used only when Shizuku is not granted, root is held, `miui.lights` is absent, and the nodes are writable. A phone that has the service keeps the same path as before, rooted or not.
- The sequence follows the report and is covered by unit tests. The project has not tried it on a custom-ROM phone yet.

## Compatibility

- Same signing key as 0.8.5, no new permission, nothing to reconfigure. Rules and colours are kept.
