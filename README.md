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

Open **StageCam Settings** with **F8** in game or from **Mod Menu → StageCam → Configure**. Mod Menu is optional. The **General** tab includes the camera HUD switches. Title and Subtitle are enabled by default. Action Bar and Boss Bar are off by default. Each layer can be switched independently. Preferences are saved in `config/cameramod/hud.properties`.

The camera uses Minecraft's title timing, formatting, and resource-pack fonts. The HUD and world are composited before the frame is resized for the second window. Chat, the hotbar, crosshair, menus, debug information, and StageCam status stay in the main window. Server HUD continues updating over the held world frame between camera passes. A paused or inactive feed presents black without rendering the world.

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

StageCam updates the virtual camera and extracts a separate view of the world before the normal frame. It composites only the selected HUD layers onto the camera frame, then lets Minecraft draw the player view independently. The camera pass uses the existing client chunk meshes and a separate frustum. Translucent terrain meshes retain the sort order used by the player view, so overlapping transparent surfaces can look different from the main view.

## Rendering and window settings

The default internal camera resolution is **1920×1080** and the camera is limited to **30 FPS**. The limiter skips the whole camera world pass before updating its frustum or extracting the scene. Camera targets are reused, and vanilla HUD layers can update on a cached frame between passes. The main game keeps its own resolution and frame limit.

Choose 15, 24, 30, 45, 60, 120 FPS or Unlimited and a preset from 854×480 to 2560×1440. Custom resolutions accept 160–4096 pixels wide and 90–2160 high, subject to device limits. The **Rendering** tab also controls particles, clouds, entity shadows and the maximum entity distance in blocks. Terrain view distance follows Minecraft and Sodium, and the feed only shows terrain the client has loaded.

The **Window** tab offers Windowed, Borderless and borderless fullscreen. Fullscreen covers the monitor without changing its video mode. Fit keeps the complete frame with black bars, Fill crops to the window, and Stretch fills it without keeping proportions. StageCam can stay on top and restore position, size and maximized state. The default window title is **StageCam**. Follow and FOV are saved per fixed camera. Handheld and Ego keep separate zoom settings. Selecting a camera remains a manual action after reconnecting.

## OBS Studio integration

1. In OBS Studio, enable the WebSocket server under **Tools → WebSocket Server Settings**. Keep authentication enabled. The default endpoint for StageCam is `localhost` on port `4455`.
2. On Windows, add a **Window Capture** source and select **StageCam**. Choose the Windows Graphics Capture method. Keep the camera window open behind Minecraft while streaming. Windows may stop WGC capture when the source window is minimized.
3. Open **StageCam Settings → OBS Integration**. Enable integration and enter the endpoint and password. Use **Test connection** to verify authentication, then **Apply connection**.
4. For **Source visibility**, use **List scenes**, select the scene, and use **List sources** to select the StageCam window capture. Apply again. Use **Show source** and **Hide source** to verify the selection. StageCam resolves the numeric scene-item ID inside the selected scene.
5. For **Scene switching**, select the StageCam program scene and a gameplay scene, or enable return to the previous program scene. StageCam switches the program output after the first camera frame and restores it on deactivation.

OBS integration is off by default. The password lives in the local client config at `config/cameramod/settings.json` and is masked in settings. Use `wss://` for a TLS endpoint. After reconnecting, StageCam reapplies the active camera state. If OBS is offline or Minecraft is terminated abruptly, OBS may keep its last scene or source visibility. During a normal camera deactivation the StageCam window displays black even if OBS is disconnected.
[OBS WebSocket 5.x protocol](https://github.com/obsproject/obs-websocket/blob/master/docs/generated/protocol.md)

## Comparing performance

Use the same world, camera position, main-window settings, Sodium settings and resource packs. Warm up chunks first. Record at least 30 seconds per row with the same OBS settings. Use a recording tool such as PresentMon for main-window average FPS, 1% lows and frame times. In Minecraft, `/stagecamstats` reports actual camera world passes per second and CPU preparation and submission times. Submission includes driver work and synchronization, so it is separate from GPU execution time. Record OBS rendering lag and GPU or memory measurements separately when available.

| Build / mode | Resolution | Camera FPS |
|---|---|---|
| Current, inactive | — | — |
| Previous port | Main framebuffer | Unlimited |
| Current | 1280×720 | 15 |
| Current | 1280×720 | 30 |
| Current | 1920×1080 | 30 |
| Current | 1920×1080 | 60 |
| Current | 2560×1440 | 30 |

Software-rendered Linux smoke tests validate render behavior and provide CPU timing samples. They do not predict throughput on the GTX 1080 Ti.

## Compatibility and manual validation

Linux smoke tests used Mesa llvmpipe on OpenGL and Vulkan. The OpenGL run also covered Sodium 0.9.2 with Iris 1.11.4 and shader packs disabled. Active Iris shader packs suspend the camera feed. OBS protocol tests used a local WebSocket 5 test server.

Windows 10/11, OBS Window Capture, Paper multiplayer and performance on the target hardware still need regression testing for 1.3.0.

1. Launch the Fabric client and create a disposable single-player world. Confirm a StageCam window appears.
2. Save two cameras at different positions and angles with `/setcam 1 1 Front` and `/setcam 2 1 Side`. Confirm `/listcams` lists both. Select each with Numpad 1/2 or `/cam 1` and `/cam 2`.
3. Move in first person while the second window shows the chosen independent view and the local player. Check that the feed shows only the HUD layers enabled in General and that the main view shows the camera markers and indicator.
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
