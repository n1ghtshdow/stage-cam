[Modrinth](https://modrinth.com/mod/stage-cam) | [Curseforge](https://www.curseforge.com/minecraft/mc-mods/stage-cam) | [GitHub](https://github.com/Flexwop-Studio/stage-cam) | [Wiki](https://github.com/Flexwop-Studio/stage-cam/wiki) | [Report Issues](https://github.com/Flexwop-Studio/stage-cam/issues)

![StageCam Textcraft Logo](https://cdn.modrinth.com/data/cached_images/e54594d3841e6023646d3740a14b3aa5aa83a53c.png)

# StageCam

StageCam adds independent cameras to Minecraft for streaming and recording. This fork targets Minecraft Java Edition 26.2 on Fabric. The original StageCam was developed by Flexwop and is distributed under the MIT license.

StageCam opens a second window when you load a world. In OBS Studio, add a Window Capture source and select the StageCam window.

---

## Features

- **Fixed Cameras** — Place up to 9 camera points per set anywhere with `/setcam <slot> <set> <n>`
- **Camera Sets** — Unlimited sets of 9 cameras each, switch with Page Up / Page Down
- **Live Second Window** — Resizable, native resolution, designed for OBS Virtual Camera
- **Follow Mode** — Fixed camera smoothly rotates to always look at the player (Numpad /)
- **Zoom** — Numpad + / - to zoom in and out in 2° FOV steps
- **Follow Modes** — Handheld and Ego camera modes that follow the player
- **Custom Names** — Name your cameras for easy management
- **Camera Indicator** — HUD element showing active set, camera, follow mode and zoom
- **Camera Markers** — Wireframe markers visible through walls in the main window
- **Persistent** — Camera positions save automatically between sessions

---

## Keybinds

| Key | Action |
|-----|--------|
| Numpad 1-9 | Switch to camera slot |
| Numpad 0 | Turn off active camera |
| Numpad , | Toggle Handheld → Ego → Off |
| Numpad / | Toggle Follow Mode |
| Numpad + | Zoom in |
| Numpad - | Zoom out |
| Page Up | Next camera set |
| Page Down | Previous camera set |

All keybinds are configurable in **Options → Controls → StageCam**.

### Camera HUD

Press **F8** in game to open **StageCam Camera HUD**. Title and Subtitle are enabled by default. Action Bar and Boss Bar are off by default. Each layer can be switched independently. Preferences are saved in `config/cameramod/hud.properties`.

The camera uses Minecraft's title timing, formatting, and resource-pack fonts. The HUD and world are composited before the frame is resized for the second window. Chat, the hotbar, crosshair, menus, debug information, and StageCam status stay in the main window. When the camera feed is paused, enabled titles mask the retained frame with black.

To check a server transition, send `/title @s times 10 40 10`, followed by `/title @s subtitle "Subtitle"` and `/title @s title "Title"`. Compare both windows, then run `/title @s clear` and `/title @s reset`. Repeat with the server's blackout glyph while changing the camera window size and GUI scale.

---

## Commands

| Command | Description |
|---------|-------------|
| `/setcam <1-9> [set] [name]` | Save the current position and angle (defaults to set 1) |
| `/renamecam <1-9> <n>` | Rename a camera in set 1 |
| `/cam <1-9> [set]` | Switch to a camera in the specified set (defaults to set 1) |
| `/camback` | Deactivate the camera |
| `/delcam <1-9>` | Delete a camera in set 1 |
| `/listcams` | List cameras in set 1 |
| `/listcams-s <set>` | List cameras in a specific set |

---

## Requirements and installation

- Minecraft Java Edition **26.2** with Java **25**
- Fabric Loader 0.20.1 or later
- Fabric API for Minecraft 26.2 (built against 0.161.1+26.2)

Place the StageCam JAR and the compatible Fabric API JAR in the Fabric profile's `mods` folder. Commands and camera files are local to the client. A Paper server can use its standard setup. The camera can render terrain and entities available to the client and stays within the client's loaded area.

Camera files retain the original `config/cameramod/<uuid>_set<N>.json` format. Copy compatible files into the profile's `config/cameramod` folder before launching. Closing the camera window deactivates its feed. Select a camera or enter Handheld mode to reopen the window.

## Building from source

From the checkout on `port/26.2`, run the wrapper with JDK 25:

```bash
./gradlew clean build
./gradlew runClient
```

On Windows, use `.\gradlew.bat clean build` and `.\gradlew.bat runClient`. The installable JAR goes in `build/libs/`. The `-sources.jar` contains source code.

## How rendering works

StageCam updates the virtual camera and extracts a separate view of the world before the normal frame. It presents the rendered world to the second window before drawing the HUD, then updates the main camera and lets Minecraft draw the player view. The camera pass uses the existing client chunk meshes and a separate frustum. Translucent terrain meshes retain the sort order used by the player view, so overlapping transparent surfaces can look different from the main view.

## Compatibility and manual validation

The standalone Fabric client passed a Linux smoke test on OpenGL and Vulkan using the Mesa llvmpipe software renderer. The OpenGL test also covered Sodium 0.9.2 with Iris 1.11.4. With Complementary Reimagined r5.10.1 active, the main view continued rendering while StageCam held the last camera frame. The feed resumed after the shader pack was disabled. Iris logged a warning about an unresolved biome uniform in that pack.

Windows 10/11, OBS Window Capture, Paper multiplayer and performance on the target hardware still need validation.

1. Launch the Fabric client and create a disposable single-player world. Confirm a StageCam window appears.
2. Save two cameras at different positions and angles with `/setcam 1 1 Front` and `/setcam 2 1 Side`. Confirm `/listcams` lists both. Select each with Numpad 1/2 or `/cam 1` and `/cam 2`.
3. Move in first person while the second window shows the chosen independent view and the local player. Check that the feed hides the HUD and that the main view shows the camera markers and indicator.
4. Test Follow, Handheld and Ego modes, zoom, set switching, rename and delete. Close the StageCam window and select a camera again. Resize the window, leave and rejoin the world, and confirm camera positions persist.
5. On Windows 10/11, add the StageCam window as an OBS Window Capture source. Repeat with the target client modpack and a Minecraft 26.2 Paper server, without installing StageCam on the server or granting operator permissions. Check capture through resize and re-open, plus frame rate with OBS running.
6. Repeat with Sodium and then Iris. Confirm enabling an Iris shader pack leaves the main view intact and disabling it allows the camera feed to resume.

## Contributing

Pull requests are welcome! If you find a bug or have a feature request, open an issue on GitHub.

Please follow the existing code style and remember to apply changes to both branches.

---

## License

This project is licensed under the MIT License — see [LICENSE](LICENSE) for details.

---

## Credits

Built with [Fabric](https://fabricmc.net/) and [Fabric API](https://github.com/FabricMC/fabric).
