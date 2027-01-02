# Changelog

This file lists the notable changes in each version of Foreshadow.

## [1.0.0-beta] - 2027-01-02

The first beta. For Minecraft 26.4.1, with OpenGL or Vulkan.

### Added

- The shadow cache now works with Vulkan too
- Frame generation (experimental, off by default), with OpenGL and Vulkan: extra frames between the real ones, adjusted to the current camera view, so that moving the camera looks smoother. Mobs, water and animations still move at the real frame rate.
- A switch "Frame generation*" on the Foreshadow page in Video Settings, and a key binding without a default key
- Lines on the F3 screen: the version, whether the shadow cache and frame generation are on, and the real and shown frames per second
- `/foreshadow` shows the status of frame generation too

### Changed

- "Prefer OpenGL" is no longer needed. The player can choose either API.

### Known limits

- Frame generation lowers the real frame rate and can add some delay: on one laptop, with one run each, 19% fewer real frames with OpenGL and 13% fewer with Vulkan, while the screen showed about 160 frames per second
- With OpenGL, frame generation only works on Windows
- With Vulkan, frame generation doesn't work while Minecraft's option "Prefer DXGI Present" is on. That option is off by default.
- The edges of the screen can warp in very fast turns, and there can be ghosting around an item in the hand. The ghosting is much more noticeable with Photon than with Complementary Unbound.
- With Vulkan, the game can draw more frames than the screen shows. On one laptop, the shadow cache raised the drawn frames by about 9%, but not the shown ones.
- On Minecraft 26.4.1, mostly Complementary Unbound has been tried in the game. Complementary Reimagined, BSL and Photon only got a short check on HIGH.
- Not tested: AMD and Intel graphics cards, Linux, macOS, and frame generation with overlays such as OBS and Discord

## [0.4.1-alpha] - 2027-01-01

For Minecraft 26.4.1. With Minecraft 26.3, stay on 0.4.0-alpha.

### Added

- Support for Minecraft 26.4.1, with Iris 1.12.5 and Sodium 0.9.4
- When the game uses Vulkan, the chat message now says how to switch to OpenGL

### Changed

- It now needs Fabric Loader 0.20.0 and Fabric API 0.170.1, or newer versions of them

### Removed

- Support for Minecraft 26.3, Iris 1.12.3 and Sodium 0.9.3

### Known limits

- Minecraft 26.4 uses Vulkan by default, and updating the game from 26.3 resets this setting, even if OpenGL was chosen before. The shadow cache only works after choosing "Prefer OpenGL" and restarting the game.
- On Minecraft 26.4.1, only Complementary Unbound has been tried in the game, on HIGH
- Photon's Modrinth page doesn't list Minecraft 26.4 yet, and Photon hasn't been tried with it

## [0.4.0-alpha] - 2027-01-01

### Added

- The shadow cache now also works with other versions of the four supported shaderpacks, so a shaderpack update no longer switches it off. Before it turns on, it checks that the shaderpack's shadow programs only draw shadows.
- A chat message, once per game session, when the version of the shaderpack hasn't been tested. `/foreshadow` shows it too.

### Changed

- An edited zip that keeps its original file name now counts as an untested version. Before, the cache stayed off with it.

### Known limits

- Other versions are recognised by their original file name, such as `BSL_v10.1.9.zip`. With a renamed zip, the cache only works if it is one of the tested versions.
- The check can't tell whether shadows look right. If they look wrong with an untested version, switch the cache off and report it.
- Of the untested versions, only Complementary Reimagined r5.9.3 has been tried in the game, on HIGH
- With an untested version, the whole shadow map is copied instead of a part of it, so the gain may be a little smaller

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
