<p align="center">
  <img src="src/main/resources/assets/foreshadow/icon.png" width="160" alt="Foreshadow icon">
</p>

# Foreshadow

Faster shadows and optional frame generation for Iris shaders, with OpenGL and Vulkan. The shadow cache currently supports Complementary Reimagined, Complementary Unbound, BSL and Photon.

**Foreshadow** is a client-side Fabric mod for Minecraft Java Edition. This is a beta, so expect bugs. Download the `.jar` from the [releases page](../../releases).

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

> **Keep the shaderpack on its default profile, HIGH, or choose MEDIUM.** The shadow cache is off with any other profile.

> **Frame generation is experimental and off by default.** It can be switched on in Video Settings, on the Foreshadow page.

## What it does

### Shadow cache

To draw shadows, shaders must determine what is visible from the sun's perspective. So every frame, the world is drawn twice: once from the player's POV and once from the sun's. The problem with that approach is that it is computationally expensive, even though the result barely changes from one frame to the next.

Foreshadow saves the terrain part of the sun's picture and reuses it for up to two frames, so two out of three frames can skip that work. This solution is called **shadow caching**. Players, mobs and other entities still get their shadows drawn every frame.

When needed, a new picture is drawn early, e.g. when the player moves or turns far enough, or when the player places or breaks a block.

Foreshadow doesn't change or include any shader files. If something isn't supported, the cache automatically turns itself off, shadows are drawn the normal way, and a chat message informs the player.

### Frame generation

Frame generation shows extra frames between the real ones, so moving the camera looks smoother. It does this with **camera reprojection**: it takes the last real frame and adjusts it to where the player looks by now. The HUD and the hand are treated separately.

- **Only camera movement gets smoother.** Mobs, water and animations still move at the real frame rate.
- **It isn't extra performance.** The real frame rate goes down, because the extra frames use some of the graphics card's time.
- **It doesn't need the shadow cache** or a certain profile, but it only runs while a shaderpack is in use.
- It pauses while the game's window isn't the active one.

## Performance

**All numbers come from exactly one laptop, with one run per case.** Results may vary. They depend on the computer, the settings and the location in the world.

### Shadow cache, by shaderpack

Measured on Minecraft 26.3 with Foreshadow 0.3.0-alpha and OpenGL. Each cell shows average fps / 1% low, with every shaderpack on its profile HIGH. The last column compares "Cache on" with "Cache off".

| | Cache off | Cache on | Results |
| :--- | :--- | :--- | :--- |
| **BSL, noon** | 108.5 / 86.4 | 126.8 / 86.3 | +17% / 0% |
| **BSL, low sun** | 108.1 / 87.8 | 126.5 / 87.9 | +17% / 0% |
| **Complementary Unbound, noon** | 116.6 / 92.0 | 130.0 / 90.4 | +12% / -2% |
| **Complementary Unbound, low sun** | 114.1 / 88.5 | 128.6 / 90.7 | +13% / +2% |
| **Complementary Reimagined, noon** | 118.2 / 91.2 | 129.6 / 89.7 | +10% / -2% |
| **Complementary Reimagined, low sun** | 115.6 / 92.0 | 130.4 / 95.1 | +13% / +3% |
| **Photon, noon** | 125.7 / 97.6 | 130.6 / 96.1 | +4% / -2% |
| **Photon, low sun** | 123.7 / 97.3 | 130.5 / 99.2 | +5% / +2% |

The slowest frames improve the least, because a frame that draws a new shadow map costs as much as before.

### Shadow cache, OpenGL and Vulkan

Measured on Minecraft 26.4.1 with Complementary Unbound on HIGH. Average fps / 1% low:

| | Cache off | Cache on | Results |
| :--- | :--- | :--- | :--- |
| **OpenGL, noon** | 118.2 / 93.1 | 131.1 / 90.2 | +11% / -3% |
| **OpenGL, low sun** | 116.2 / 91.5 | 132.1 / 95.1 | +14% / +4% |
| **Vulkan, noon** | 151.7 / 116.2 | 163.3 / 114.3 | +8% / -2% |
| **Vulkan, low sun** | 151.7 / 120.4 | 167.4 / 120.2 | +10% / 0% |

**With Vulkan, not every frame reached the screen.** The game drew more frames with the cache on, but this 165 Hz screen showed about 143 per second with the cache on and off. With OpenGL, practically every frame was shown, so there the whole gain was visible.

### Frame generation

Measured on Minecraft 26.4.1 with Complementary Unbound on its heaviest profile, ULTRA, where the shadow cache is off. The screen has 165 Hz.

| | OpenGL, off | OpenGL, on | Vulkan, off | Vulkan, on |
| :--- | :--- | :--- | :--- | :--- |
| **Real frames per second** | 75.4 | 61.3 (-19%) | 97.0 | 84.4 (-13%) |
| **Frames shown per second** | 75 | 160 | 79 | 161 |
| **Typical time between two shown frames** | 13.3 ms | 6.1 ms | 12.1 ms | 6.1 ms |
| **The slowest 1% took at least** | 15.3 ms | 9.2 ms | 24.4 ms | 8.3 ms |

Three things to keep in mind with these numbers:

- **"79 to 161" with Vulkan isn't all due to extra frames.** With frame generation off, the game drew 97 frames per second, but the screen showed only 79 of them. Part of the difference is that these lost frames no longer go missing.
- **With OpenGL, the estimated mouse delay went up,** from about 27 to 31 ms. With Vulkan, it went from about 29 to 25 ms.
- **The shadow cache's gain wasn't visible on this 165 Hz screen with Vulkan:** the game drew more frames, but the screen showed about as many as before.

### What I found

- **Frame times:** with frame generation on, the frames arrive evenly with both. Without it, OpenGL is clearly more even than Vulkan.
- **Real frames:** Vulkan draws more of them than OpenGL, and frame generation costs less there.
- **Delay:** the time from moving the mouse to seeing it is estimated from two measurements, not measured directly. A click can still take a little longer to show, because it has to wait for the next real frame.
- **Slow frames:** single slow frames still happen, more often with OpenGL. In play, F3 showed short drops to about 45 fps. I don't know if frame generation makes them worse.

### How I tested

#### My specs

| Component | Specification |
| :--- | :--- |
| **System** | Laptop |
| **CPU** | Intel Core i7-14650HX (undervolted) |
| **GPU** | NVIDIA RTX 5060 Laptop GPU (undervolted) |
| **RAM** | 32 GB (8 GB allocated to the game) |
| **OS** | Windows 11 |
| **GPU driver** | NVIDIA 616.92 |

#### Game settings

For the comparison by shaderpack: Minecraft 26.3, Iris 1.12.3 and Sodium 0.9.4, with BSL v10.1.10, Complementary Unbound r5.10.1, Complementary Reimagined r5.10.1 and Photon v1.4, each on its default profile (HIGH). For the others: Minecraft 26.4.1, Iris 1.12.5 and Sodium 0.9.4, with Complementary Unbound r5.10.1. Always 1920x1200 fullscreen, render distance 32, simulation distance 12.

#### Method

A small benchmark mod flew the same recorded 7.5 seconds eight times in one start of the game, with the sun frozen: four times at noon and four times with low sun. Each time, the cache or frame generation was on, off, off and on again, so that a steady change during the run cancels out. I chose this piece because its gain was the closest to that of a longer route in earlier benchmarks with Complementary.

#### FPS limit

There was no fps limit. Frame generation shows slightly fewer frames than the screen could, here about 161 per second on 165 Hz.

#### Accuracy

Each number comes from only 15 seconds, so small differences can be chance, above all in the 1% low. In an earlier benchmark, the game without Foreshadow and with the cache off differed by 0.1% in average fps.

The frame generation runs used test builds of this version. One part that shortens the delay was only on for about half of the time, to compare it. In the release it is always on.

## Requirements

| | Version |
| :--- | :--- |
| Minecraft Java Edition | 26.4.1 |
| [Fabric Loader](https://fabricmc.net/use/installer/) | 0.20.0 or newer |
| [Fabric API](https://modrinth.com/mod/fabric-api) | 0.170.1 or newer |
| [Sodium](https://modrinth.com/mod/sodium) | 0.9.4 |
| [Iris](https://modrinth.com/mod/iris) | 1.12.5 |
| Java | 25 |
| Graphics API | OpenGL or Vulkan. With OpenGL, frame generation only works on Windows. |

For Minecraft 26.3, use [Foreshadow 0.4.0-alpha](../../releases/tag/v0.4.0-alpha).

For the shadow cache, one of these shaderpacks is needed as the original zip. These are the tested versions; other versions usually work too, with a message in chat:

| Shaderpack | Version |
| :--- | :--- |
| Complementary Reimagined ([Modrinth](https://modrinth.com/shader/complementary-reimagined) or [CurseForge](https://www.curseforge.com/minecraft/shaders/complementary-reimagined)) | r5.10.1 |
| Complementary Unbound ([Modrinth](https://modrinth.com/shader/complementary-unbound)) | r5.10.1 |
| BSL ([Modrinth](https://modrinth.com/shader/bsl-shaders)) | v10.1.10 |
| Photon ([Modrinth](https://modrinth.com/shader/photon-shader)) | v1.4 |

Foreshadow requires Sodium and doesn't replace it.

## Installation

1. Install Fabric Loader for Minecraft 26.4.1.
2. Put Fabric API, Sodium, Iris and Foreshadow in the `mods` folder.
3. Put the zip of a supported shaderpack in the `shaderpacks` folder. Don't unzip, edit or rename it.
4. Start the game, select the shaderpack and leave it on its default profile, HIGH, or choose MEDIUM.
5. Join a world and run `/foreshadow`. It should say that the cache is on.
6. To try frame generation, switch it on in Video Settings, on the Foreshadow page.

Minecraft 26.4 uses Vulkan by default. The API can be changed under "Graphics API" in Video Settings and needs a restart. Foreshadow works with both.

## Settings

The shadow cache is on by default, and frame generation is off. There are two ways to switch them on or off, and neither needs a restart:

- **Video Settings:** open the Foreshadow page. Point at "Shadow cache" or "Frame generation*" to see what it does and its status.
- **Key bindings:** "Shadow cache on/off" and "Frame generation on/off" in Controls. No key is set by default.

The F3 screen shows the version, whether both features are on, and the real and shown frames per second while frame generation runs. The game's own fps number only counts real frames. `/foreshadow` shows the status too, with the reason if something is off.

## Compatibility and known limits

### Shadow cache

- The cache only works with the profiles HIGH and MEDIUM.
- It stays off while the shaderpack's coloured lighting is on.
- If a shader option that isn't known to be safe is changed, the cache turns off and a chat message names the option. It turns on again when the option is changed back.
- Versions not listed above work if they pass a safety check and keep their original file name, but their shadows haven't been tested. Other shaderpacks and unpacked folders don't work.
- It stays off when Distant Horizons, Voxy or Colorwheel is installed, because I haven't tried them together yet.
- There is no gain in the Nether, because the supported shaderpacks have no shadow map there.
- Shadows of waving plants, new chunks and blocks changed by someone else can be up to two frames late. When the player places or breaks a block, its shadow updates together with the block.

### Frame generation

- It lowers the real frame rate and can add some delay. It helps most when the real frame rate is well below the screen's refresh rate. It doesn't step aside by itself when the game is already fast enough.
- The edges of the screen can warp in very fast turns, and there can be ghosting around an item in the hand, such as a torch. The ghosting is much more noticeable with Photon than with Complementary Unbound.
- Short hiccups are possible, for example while flying into new terrain.
- In third person and while a menu is open, frames are only repeated and not adjusted to the camera.
- It keeps running in menus and while the game is paused, so it uses more power there too.
- With OpenGL it only works on Windows. With Vulkan, the graphics card needs a free compute queue. If something is missing, it stays off and says why.
- With Vulkan, it doesn't work while Minecraft's option "Prefer DXGI Present" is on. That option is off by default.
- On Windows, the game's work on the graphics card gets a lower priority while frame generation runs, so that the extra frames arrive on time. This is undone when it stops. If that isn't possible, frame generation runs without it, and `/foreshadow` says so. The lower priority may cause stutter in overlays, or lower fps next to another heavy program. I haven't tested this.
- If no frame reaches the window for about a quarter of a second, frame generation may restart, or turn itself off until the game restarts. A chat message says so when it stays off.
- A frame that can't be adjusted to the camera because of an error is shown as it is. If that keeps happening, frame generation turns itself off and says why.
- It needs extra graphics memory: about 250 MB at 1920x1200, 400 MB at 2560x1440 and 900 MB at 3840x2160. This is an estimate from the number and size of the pictures it keeps, not a measurement.

### Both

- With other versions of Iris or Sodium, Foreshadow stays off.

**Tested on:** two Windows 11 computers, the benchmark one (RTX 5060 Laptop) and another one with an RTX 4070 Super. Sodium 0.9.4, Complementary Unbound, BSL and Photon were only tested on the laptop, and BSL and Photon only on HIGH. Those tests were on Minecraft 26.3. On 26.4.1, everything was tested on the laptop, and mostly with Complementary Unbound: the shadow cache on HIGH and frame generation on HIGH and ULTRA, each with OpenGL and Vulkan. Unbound on MEDIUM only got a short check, also with both. Reimagined, BSL and Photon only got a short check of both features on HIGH, with Vulkan, and Photon also with OpenGL. They ran without errors. Resizing and minimising the window, switching fullscreen and Alt+Tab worked with frame generation on, with both APIs. During play testing on Minecraft 26.3, I didn't notice any visual difference between shadow caching on and off.

**Not tested yet:** longer play with the other three shaderpacks on Minecraft 26.4.1 (Photon's Modrinth page doesn't list 26.4 yet), the profile MEDIUM on 26.4.1 with any of those three, AMD and Intel GPUs, laptops that switch between two graphics chips, Linux, macOS, multiplayer servers and long sessions. Frame generation hasn't been tested with overlays such as OBS and Discord, with HDR, or with a second screen either. I used an earlier version with many other mods, but I haven't tested this release with them. Reports about any of these are welcome.

## FAQ

**Do shadows look the same?**
Not pixel for pixel. The shadows of waving plants can be up to two frames old, for example. I haven't noticed a difference while playing, but I'd like to know if someone does.

**Why is the cache off?**
Run `/foreshadow` to see the reason. The most likely one is that the shaderpack isn't on HIGH or MEDIUM. It can also be coloured lighting, another changed shader option, a different shaderpack file, a different version of Iris or Sodium, an incompatible mod, or being in the Nether.

**Does it work with other shaderpacks?**
It works with Complementary Reimagined, Complementary Unbound, BSL and Photon. Others can be used with Foreshadow installed, but the cache stays off. Frame generation isn't tied to these four, but it has only been tested with them, and mostly with Complementary Unbound.

**Does it work on AMD, Intel, Linux or macOS?**
I don't know yet. I've only tested it on Windows 11 with NVIDIA graphics cards.

**Does the server need it?**
No, it only runs on the player's computer. I haven't tested it on multiplayer servers yet.

**Does it work with Vulkan?**
Yes, both the shadow cache and frame generation do, since 1.0.0-beta.

**Should I use OpenGL or Vulkan?**
That's up to the player. On my laptop, Vulkan drew more frames, and OpenGL showed them more evenly. With frame generation on, both were even. Other computers can behave differently, so it's worth trying both.

**Why does F3 show fewer fps with frame generation on?**
The game only counts real frames, and there are fewer of them. Foreshadow's own lines on F3 show both numbers.

## Coming next

More beta versions that fix what players report and cover more graphics cards, above all AMD and Intel. The full release comes when the mod is stable.

## Reporting bugs

Please open an issue with the [bug report form](../../issues/new?template=bug_report.yml). First, check if the problem still happens with the shadow cache off and with frame generation off, because that shows whether Foreshadow is the cause.

Logs can contain the computer's user name, the Minecraft name, server addresses and chat messages. Remove them before posting.

## How it was made

Foreshadow's code and tests were written by Claude, an AI model made by Anthropic, using Claude Code. I direct the project: I decide what it does and test it in the game. I have not read the code myself so far. A separate AI agent reviewed it, but no human programmer has.

I also used AI to help write the documentation and to make the icon.

Code reviews are very welcome.

## License

Foreshadow is licensed under [LGPL-3.0-only](LICENSE), which builds on the [GPL-3.0](LICENSE.GPL). Anyone is welcome to use it, change it and share their own version. Changed versions that are shared must stay under the same license, make their source code available and keep the copyright notices.

## Credits

Thanks to the people behind Complementary, BSL, Photon, Iris, Sodium and Fabric. Foreshadow wouldn't exist without their work.

Foreshadow is an independent project. It is not affiliated with or endorsed by the authors of Complementary, BSL, Photon, Iris or Sodium.
