<p align="center">
  <img src="src/main/resources/assets/foreshadow/icon.png" width="160" alt="Foreshadow icon">
</p>

# Foreshadow

Faster shadows for Iris shaders. Currently supports Complementary Reimagined, Complementary Unbound, BSL and Photon (OpenGL only).

**Foreshadow** is a client-side Fabric mod for Minecraft Java Edition. This is an alpha, so expect bugs. Download the `.jar` from the [releases page](../../releases).

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

> **Keep the shaderpack on its default profile, HIGH, or choose MEDIUM.** The shadow cache is off with any other profile.

> **Choose "Prefer OpenGL" as the Graphics API in Video Settings, then restart the game.** Minecraft 26.4 uses Vulkan by default, and the shadow cache is off with it. Updating from 26.3 resets this setting, even if OpenGL was chosen before.

## What it does

To draw shadows, shaders must determine what is visible from the sun's perspective. So every frame, the world is drawn twice: once from the player's POV and once from the sun's. The problem with that approach is that it is computationally expensive, even though the result barely changes from one frame to the next.

Foreshadow saves the terrain part of the sun's picture and reuses it for up to two frames, so two out of three frames can skip that work. This solution is called **shadow caching**. Players, mobs and other entities still get their shadows drawn every frame.

When needed, a new picture is drawn early, e.g. when the player moves or turns far enough, or when the player places or breaks a block.

Foreshadow doesn't change or include any shader files. If something isn't supported, the cache automatically turns itself off, shadows are drawn the normal way, and a chat message informs the player.

## Performance

**Measured on exactly one device, with one run per shaderpack, on Minecraft 26.3 with Foreshadow 0.3.0-alpha.** Each cell shows average fps / 1% low, with every shaderpack on its profile HIGH. The last column compares "Cache on" with "Cache off".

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

Results may vary. They depend on the computer, the settings and the location in the world. The slowest frames improve the least, because a frame that draws a new shadow map costs as much as before.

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

Minecraft 26.3, Iris 1.12.3 and Sodium 0.9.4, with BSL v10.1.10, Complementary Unbound r5.10.1, Complementary Reimagined r5.10.1 and Photon v1.4, each on its default profile (HIGH). 1920x1200 fullscreen, render distance 32, simulation distance 12.

#### Method

A small benchmark mod flew the same recorded 7.5 seconds eight times in one start of the game, with the sun frozen: four times at noon and four times with low sun. Each time, the cache was on, off, off and on again, so that a steady change during the run cancels out. I chose this piece because its gain was the closest to that of a longer route in earlier benchmarks with Complementary.

#### FPS limit

There was no fps limit.

#### Accuracy

Each number comes from only 15 seconds, so small differences can be chance, above all in the 1% low. In an earlier benchmark, the game without Foreshadow and with the cache off differed by 0.1% in average fps.

## Requirements

| | Version |
| :--- | :--- |
| Minecraft Java Edition | 26.4.1 |
| [Fabric Loader](https://fabricmc.net/use/installer/) | 0.20.0 or newer |
| [Fabric API](https://modrinth.com/mod/fabric-api) | 0.170.1 or newer |
| [Sodium](https://modrinth.com/mod/sodium) | 0.9.4 |
| [Iris](https://modrinth.com/mod/iris) | 1.12.5 |
| Java | 25 |
| Graphics | OpenGL only ("Prefer OpenGL" in Video Settings) |

For Minecraft 26.3, use [Foreshadow 0.4.0-alpha](../../releases/tag/v0.4.0-alpha).

And one of these shaderpacks, as the original zip. These are the tested versions; other versions usually work too, with a message in chat:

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
4. Start the game, set "Graphics API" to "Prefer OpenGL" in Video Settings and restart the game.
5. Select the shaderpack and leave it on its default profile, HIGH, or choose MEDIUM.
6. Join a world and run `/foreshadow`. It should say that the cache is on.

## Settings

The shadow cache is on by default. There are two ways to switch it on or off, and neither needs a restart:

- **Video Settings:** open the Foreshadow page. Point at "Shadow cache" to see its status.
- **Key binding:** "Shadow cache on/off" in Controls. No key is set by default.

## Compatibility and known limits

- The cache only works with the profiles HIGH and MEDIUM.
- It stays off while the shaderpack's coloured lighting is on.
- If a shader option that isn't known to be safe is changed, the cache turns off and a chat message names the option. It turns on again when the option is changed back.
- Versions not listed above work if they pass a safety check and keep their original file name, but their shadows haven't been tested. Other shaderpacks and unpacked folders don't work.
- With other versions of Iris or Sodium, or with Vulkan, the cache stays off.
- It also stays off when Distant Horizons, Voxy or Colorwheel is installed, because I haven't tried them together yet.
- There is no gain in the Nether, because the supported shaderpacks have no shadow map there.
- Shadows of waving plants, new chunks and blocks changed by someone else can be up to two frames late. When the player places or breaks a block, its shadow updates together with the block.

**Tested on:** two Windows 11 computers, the benchmark one (RTX 5060 Laptop) and another one with an RTX 4070 Super. Sodium 0.9.4, Complementary Unbound, BSL and Photon were only tested on the laptop, and BSL and Photon only on HIGH. Those tests were on Minecraft 26.3. On 26.4.1, only Complementary Unbound has been tested so far, on the laptop and on HIGH. During play testing on Minecraft 26.3, I didn't notice any visual difference between shadow caching on and off.

**Not tested yet:** the other three shaderpacks on Minecraft 26.4.1 (Photon's Modrinth page doesn't list 26.4 yet), AMD and Intel GPUs, Linux, macOS, multiplayer servers and long sessions. I used an earlier version with many other mods, but I haven't tested this release with them. Reports about any of these are welcome.

## FAQ

**Do shadows look the same?**
Not pixel for pixel. The shadows of waving plants can be up to two frames old, for example. I haven't noticed a difference while playing, but I'd like to know if someone does.

**Why is the cache off?**
Run `/foreshadow` to see the reason. The most likely ones are that the game uses Vulkan, or that the shaderpack isn't on HIGH or MEDIUM. It can also be coloured lighting, another changed shader option, a different shaderpack file, a different version of Iris or Sodium, an incompatible mod, or being in the Nether.

**Does it work with other shaderpacks?**
It works with Complementary Reimagined, Complementary Unbound, BSL and Photon. Others can be used with Foreshadow installed, but the cache stays off.

**Does it work on AMD, Intel, Linux or macOS?**
I don't know yet. I've only tested it on Windows 11 with NVIDIA graphics cards.

**Does the server need it?**
No, it only runs on the player's computer. I haven't tested it on multiplayer servers yet.

**Does it work with Vulkan?**
Not yet. Minecraft 26.4 uses Vulkan by default, so choose "Prefer OpenGL" in Video Settings and restart the game. Support for Vulkan is planned.

## Coming next

This feature is planned and is not in this version.

**Camera reprojection (experimental):** a form of frame generation. It creates extra frames between the real ones by adapting the last frame to the current camera view, so camera movement should feel smoother. Mobs, water and animations still update at the real frame rate.

It has a cost: it lowers the real frame rate somewhat and adds some click delay.

## Reporting bugs

Please open an issue with the [bug report form](../../issues/new?template=bug_report.yml). First, check if the problem still happens with the shadow cache off, because that shows whether Foreshadow is the cause.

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
