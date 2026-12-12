![Rainbows & Stuff](branding/banner.png)

<p align="center">
<a href="https://modrinth.com/user/Teziiy"><img src="https://img.shields.io/badge/Modrinth-Teziiy-1bd96a?style=for-the-badge&logo=modrinth&logoColor=white&labelColor=3a3a3a" alt="Modrinth Teziiy"></a>
<a href="https://www.curseforge.com/minecraft/mc-mods/rainbows-stuff"><img src="https://img.shields.io/badge/CurseForge-Download-f16436?style=for-the-badge&logo=curseforge&logoColor=white&labelColor=3a3a3a" alt="CurseForge Download"></a>
<a href="https://github.com/Teziiy/rainbows-and-stuff"><img src="https://img.shields.io/badge/GitHub-Source-6e40c9?style=for-the-badge&logo=github&logoColor=white&labelColor=3a3a3a" alt="GitHub Source"></a>
<a href="https://github.com/Teziiy/rainbows-and-stuff/issues"><img src="https://img.shields.io/badge/Issues-Report%20a%20bug-e5534b?style=for-the-badge&logo=github&logoColor=white&labelColor=3a3a3a" alt="Issues Report a bug"></a>
</p>

A client-side Fabric mod for Minecraft 26.4. Smooth, glowing rainbows appear in the sky after rain, arcing between soft clouds opposite the sun, just like the real thing.

![A rainbow over the sea](gallery/01_rainbow.png)

- 8 rainbow types, including the very rare **Leprechaun Pig**
- Weather-aware: vivid after thunderstorms, faint in drizzle
- Subtle twinkling and reflections on the sea
- Settings screen (`/rainbow settings` or Mod Menu)
- `/rainbow [type] [seconds]` to summon any type, `/rainbow clear` to send it away
- Client-side only: works on any server, including vanilla ones

![The Leprechaun Pig](gallery/leprechaun_pig_run.gif)

## Building

Requires Java 25.

```
./gradlew build
```

The mod jar is written to `build/libs/`.

`./gradlew runClient` starts a test game. `./gradlew runClientGameTest` plays through every rainbow type by itself and captures the gallery screenshots (the capture code is in `src/gametest` and isn't part of the released mod).

## Licence

[MIT](LICENSE): free to use, change and share, as long as the copyright notice is kept.
