# Aura 0.8.9

Fixes for older HyperOS 4 builds and truer colours on the ring.

## Rainbow, Alert and Charging on HyperOS 4.0.3.0

- On HyperOS 4 builds before 4.0.8.0, Rainbow and Alert no longer stay dark: they use the clear-then-colour steps those builds still accept.
- The Charging animation now lights one second and goes dark for one second for the whole duration, instead of stopping after the first flash.
- HyperOS 4.0.8.0 and newer keep the smooth in-place recolour, and HyperOS 3 is unchanged.

## Colours that match the swatch

- The eight quick colours on each app card (red, orange, yellow, green, cyan, blue, purple) are now fully saturated, so the ring lights red, green and purple instead of pink, mint and light blue.

## Compatibility

- Same signing key as 0.8.8, no new permission, nothing to reconfigure. Rules, colours and settings are kept.
