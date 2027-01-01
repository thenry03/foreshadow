# Changelog

This file lists the notable changes in each version of Foreshadow.

## [0.3.0-alpha] - 2027-01-01

### Added

- Support for BSL v10.1.10 with the profiles HIGH and MEDIUM
- Support for Photon v1.4 with the profiles HIGH and MEDIUM

### Known limits

- With BSL and Photon, only HIGH has been tried in the game. MEDIUM uses the same shadow code but hasn't been tried.
- The shadow cache stays off while coloured lighting is on in BSL or Photon

## [0.2.0-alpha] - 2027-01-01

### Added

- Support for Complementary Unbound r5.10.1
- Support for the profile MEDIUM, next to HIGH, with both Complementary Reimagined and Complementary Unbound
- A chat message that says the profile LOW isn't supported. The shadow cache stays off with it, as before.

### Changed

- When a shaderpack draws its shadows in an unusual way, the message now says which way
- The message that the shadow cache waits for a shaderpack is no longer shown if one was chosen in the meantime

## [0.1.1-alpha] - 2026-12-31

### Added

- Support for Sodium 0.9.4. Sodium 0.9.3 still works.

## [0.1.0-alpha] - 2026-12-30

First public version, for Minecraft 26.3, Iris 1.12.3 and Sodium 0.9.3.

### Added

- Shadow cache for Complementary Reimagined r5.10.1, which reuses the solid terrain part of the shadow map for up to two frames
- Foreshadow page in Sodium's Video Settings, with a switch for the shadow cache
- Optional key binding, "Shadow cache on/off", with no key set at first
- Automatic switch-off with other shaderpacks, other versions of Iris or Sodium, and Vulkan
- Automatic switch-off when a changed shader option is not known to be safe with the cache, with a chat message that names the option
- `/foreshadow` command, which shows the mod's status
