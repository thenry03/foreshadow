<p align="center">
  <img src="src/main/resources/assets/foreshadow/icon.png" width="160" alt="Foreshadow icon">
</p>

# Foreshadow

Faster shadows for Iris shaders. Currently supports Complementary Reimagined r5.10.1 (OpenGL only).

**Foreshadow** is a client-side Fabric mod for Minecraft Java Edition. This is an alpha, so expect bugs. Download the `.jar` from the [releases page](../../releases).

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

> **Keep Complementary Reimagined on its default profile, HIGH.** The shadow cache is off with any other profile.

## What it does

To draw shadows, shaders must determine what is visible from the sun's perspective. So every frame, the world is drawn twice: once from the player's POV and once from the sun's. The problem with that approach is that it is computationally expensive, even though the result barely changes from one frame to the next.

Foreshadow saves the terrain part of the sun's picture and reuses it for up to two frames, so two out of three frames can skip that work. This solution is called **shadow caching**. Players, mobs and other entities still get their shadows drawn every frame.

When needed, a new picture is drawn early, e.g. when the player moves or turns far enough, or when the player places or breaks a block.

Foreshadow doesn't change or include any shader files. If something isn't supported, the cache automatically turns itself off, shadows are drawn the normal way, and a chat message informs the player.

## Performance

**Measured on exactly one device, with one run per case.** Each cell shows average fps / 1% low. "FS" is Foreshadow, and the last column compares "FS, cache on" with "No mod".

| | No mod | FS, cache off | FS, cache on | Results |
| :--- | :--- | :--- | :--- | :--- |
| **Route, noon** | 112.4 / 68.9 | 112.5 / 70.0 | 124.7 / 72.6 | +11% / +5% |
| **Route, low sun** | 108.3 / 67.0 | 108.2 / 67.1 | 122.9 / 69.6 | +13% / +4% |
| **Jungle, noon** | 83.3 / 64.4 | 83.0 / 65.2 | 95.2 / 70.5 | +14% / +9% |
| **Jungle, low sun (best case)** | 63.4 / 50.7 | 63.2 / 52.8 | 84.1 / 56.9 | +33% / +12% |
| **New chunks, noon** | 86.5 / 51.8 | 86.8 / 50.5 | 93.8 / 56.5 | +8% / +9% |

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

Minecraft 26.3, Iris 1.12.3, Sodium 0.9.3 and Complementary Reimagined r5.10.1 on its default profile (HIGH). 1920x1200 fullscreen, render distance 32, simulation distance 12.

#### Method

A small benchmark mod flew the same recorded 3-minute route each time, with the sun frozen. The jungle was measured separately. "No mod" means that Foreshadow was removed.

#### FPS limit

The driver limited the game to 162 fps. With the cache on, over half the frames in the forest reached that limit, so the gain there may be larger.

#### Accuracy

"No mod" and "cache off" should be equal. On the route, they differed by 0.1% in average fps and by up to 1.6% in the 1% low, so the gains in 1% low are less certain.

## Requirements

| | Version |
| :--- | :--- |
| Minecraft Java Edition | 26.3 |
| [Fabric Loader](https://fabricmc.net/use/installer/) | 0.19.5 or newer |
| [Fabric API](https://modrinth.com/mod/fabric-api) | 0.161.0 or newer |
| [Sodium](https://modrinth.com/mod/sodium) | 0.9.3 or 0.9.4 |
| [Iris](https://modrinth.com/mod/iris) | 1.12.3 |
| Complementary Reimagined ([Modrinth](https://modrinth.com/shader/complementary-reimagined) or [CurseForge](https://www.curseforge.com/minecraft/shaders/complementary-reimagined)) | r5.10.1, original zip |
| Java | 25 |
| Graphics | OpenGL only |

Foreshadow requires Sodium and doesn't replace it.

## Installation

1. Install Fabric Loader for Minecraft 26.3.
2. Put Fabric API, Sodium, Iris and Foreshadow in the `mods` folder.
3. Put the Complementary Reimagined r5.10.1 zip in the `shaderpacks` folder. Don't unzip or edit it.
4. Start the game, select the shaderpack and leave it on its default profile, HIGH.
5. Join a world and run `/foreshadow`. It should say that the cache is on.

## Settings

The shadow cache is on by default. There are two ways to switch it on or off, and neither needs a restart:

- **Video Settings:** open the Foreshadow page. Point at "Shadow cache" to see its status.
- **Key binding:** "Shadow cache on/off" in Controls. No key is set by default.

## Compatibility and known limits

- The cache only works with Complementary Reimagined's default profile, HIGH.
- If a shader option that isn't known to be safe is changed, the cache turns off and a chat message names the option. It turns on again when the option is changed back.
- Only the original r5.10.1 zip works. Other versions, other shaderpacks, edited copies and unpacked folders don't.
- With other versions of Iris or Sodium, or with Vulkan, the cache stays off.
- It also stays off when Distant Horizons, Voxy or Colorwheel is installed, because I haven't tried them together yet.
- There is no gain in the Nether, because the shaderpack has no shadow map there.
- If the cache is turned on at the title screen or just before turning shaders on, chat can say that it waits for a shader pack although it already works. `/foreshadow` shows the true status.
- Shadows of waving plants, new chunks and blocks changed by someone else can be up to two frames late. When the player places or breaks a block, its shadow updates together with the block.

**Tested on:** two Windows 11 computers, the benchmark one (RTX 5060 Laptop) and another one with an RTX 4070 Super. Sodium 0.9.4 was only tested on the laptop. During play testing, I didn't notice any visual difference between shadow caching on and off.

**Not tested yet:** AMD and Intel GPUs, Linux, macOS, multiplayer servers and long sessions. I used an earlier version with many other mods, but I haven't tested this release with them. Reports about any of these are welcome.

## FAQ

**Do shadows look the same?**
Not pixel for pixel. The shadows of waving plants can be up to two frames old, for example. I haven't noticed a difference while playing, but I'd like to know if someone does.

**Why is the cache off?**
Run `/foreshadow` to see the reason. The most likely one is that the shaderpack isn't on its HIGH profile. It can also be a changed shader option, a different shaderpack file, a different version of Iris or Sodium, Vulkan, an incompatible mod, or being in the Nether.

**Does it work with other shaderpacks?**
Not yet. They can be used with Foreshadow installed, but the cache stays off.

**Does it work on AMD, Intel, Linux or macOS?**
I don't know yet. I've only tested it on Windows 11 with NVIDIA graphics cards.

**Does the server need it?**
No, it only runs on the player's computer. I haven't tested it on multiplayer servers yet.

**Will it support Minecraft 26.4?**
Not in this version. Minecraft 26.4 uses Vulkan by default, and Foreshadow only works with OpenGL for now.

## Coming next

This feature is planned and is not in 0.1.1-alpha.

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

Thanks to the people behind Complementary Reimagined, Iris, Sodium and Fabric. Foreshadow wouldn't exist without their work.

Foreshadow is an independent project. It is not affiliated with or endorsed by the authors of Complementary, Iris or Sodium.
