# Better Overworld Sky

A lightweight, **Vanilla+ client-side mod** for **Minecraft Java / Fabric 26.3** that enhances the Overworld night sky with zero FPS loss.

Built natively for Minecraft 26.3's **RenderPearl** graphics API (compatible with both **Vulkan** and **OpenGL**), all sky geometry is pre-baked into static GPU buffers with zero per-frame CPU mesh regeneration.

---

## Features

- **3-Layer Parallax Starfield:** Distant, mid, and foreground star layers with realistic O/B/A/F/G/K/M spectral colors, crisp pixel-art bright stars, and smooth angular camera parallax.
- **Slow, Asynchronous Twinkling:** 36 independent quasi-periodic twinkle buckets (12 per depth layer) so stars shimmer organically without pulsing in unison.
- **Realistic Milky Way:** Softly feathered galactic dust clouds with the **Great Rift** dark dust lane, warmer Sagittarius galactic core bulge, and 2,200 crisp micro-stars.
- **Naked-Eye Planets & Astronomical Calendar:** Mercury, Venus, Mars, Jupiter, and Saturn rendered as steady pixel-art stars along Minecraft's ecliptic plane, synced to the world clock (default **48 Minecraft days = 1 astronomical year**, configurable).
- **Pixel-Art North Star (Polaris):** Fixed to true North (`-Z`) for natural nighttime navigation.
- **Soft Lunar Halo & 22° Ice-Crystal Ring:** Phase-aware radial lunar glow plus a pixel-art 22° ice halo with moon dogs in cold/frozen biomes.
- **Shooting Stars & Cold-Biome Auroras:** Zero-allocation meteor pool and layered northern lights in snowy/frozen biomes.
- **Biome & Altitude Sky Profiles:** Smooth transitions across 11 Overworld biome profiles (Arid Deserts/Badlands, High Mountains, Cold/Snowy, Extreme Frozen, Oceans, Swamps, Jungles, Pale Garden, Cherry Grove, Mushroom Fields) plus observatory clarity above `Y = 110`. Compatible with modded biomes via tags and temperature.

---

## Requirements

- **Minecraft:** `26.3`
- **Fabric Loader:** `>= 0.19.5`
- **Fabric API:** `26.3`
- **Java:** `25`
- **Environment:** Client-only (no server installation needed)

---

## Commands

Both `/bos` and `/betteroverworldsky` are available:

- `/bos sky` — Shows the current astronomical calendar date, visible planets with elongation/brightness, active biome sky profile, and altitude clarity bonus.
- `/bos reload` — Reloads `config/better_overworld_sky.json` and rebuilds static sky buffers live without restarting.
- `/bos toggle` — Instantly enables or disables sky enhancements.
- `/bos status` — Displays active feature toggles.

---

## Configuration

Generated automatically at `config/better_overworld_sky.json`. You can adjust star count, parallax strength, twinkle speed, Milky Way opacity, astronomical year length (`astronomicalYearDays`, default `48`), biome transition speed, lunar halo, shooting stars, and auroras, then run `/bos reload` in-game.

---

## Building from Source

```bash
./gradlew build
```

The compiled mod JAR is output to `build/libs/better_overworld_sky-<version>.jar`.

## License

MIT License — see [LICENSE](LICENSE).
