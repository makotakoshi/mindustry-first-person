# First Person (Mindustry mod)

Play Mindustry from your unit's eyes. Press **F6** in any game to switch between the normal top-down view and a 3D first-person view.

Everything is built from the game's own sprites and drawing code, so **every block, unit, bullet and effect from every mod works automatically**: no 3D models needed.

> **Desktop only.** Windows recommended. Linux and macOS are untested: there you look around by dragging with the
> right mouse button. **Does not work on Android** (the mod ships a desktop-only jar).

- **Game version:** Mindustry v160.8 (Java mod, desktop)
- **Client-side:** only changes your own view and controls; works in multiplayer without others installing it.
- **Status:** early (0.x). Expect rough edges.

> **About this mod:** made for fun, and written with [Claude](https://claude.ai) (Anthropic's AI assistant).
> It's a rough proof that first-person Mindustry can work using only the game's own sprites. Take it as a base:
> fork it, add real 3D models for blocks and units, better effects, new controls, whatever you like.

## Controls

| Key | Action |
| --- | --- |
| F6 | Toggle first person |
| Mouse | Look around |
| WASD | Move where you look |
| Shift | Boost (mechs that can fly) |
| Left click | Shoot, or place the selected block (hold and sweep for lines) |
| R / scroll | Rotate the block (default rotation follows your view) |
| Right click | Cancel the selected block; with nothing selected, hold to deconstruct what you aim at |
| Middle click | Copy the block you are looking at |
| Hold Left Alt | Free the mouse: use menus and pick a block from the build menu |

## Features

- **3D world:** floors and ores, deep liquids lower, cliffs and static walls as raised blocks, buildings as boxes with heights by type, distance fog.
- **Live block tops:** the game's own 2D drawing of buildings within ~40 tiles is captured every frame and used as the top of each box, so turrets aim, conveyors move and crafters animate.
- **Stacked-sprite 3D:** turret heads (raised, aiming and recoiling) and units (turning with their real heading) are drawn as dense stacks of their sprite, so they look solid.
- **Combat:** bullets (with trails), lasers as ribbons along their real path, explosions, muzzle flashes, hit sparks and fires in 3D; puddles flat on the ground.
- **HUD:** crosshair, hit and kill markers, damage flash, health and shield bars, name and health of the enemy you aim at.
- **Building:** place, rotate, deconstruct and copy blocks in 3D with green/red ghost boxes, plus your build queue.

## Known limitations

- Desktop only; no Android build.
- Mouse capture uses the Windows API. On Linux and macOS the mod falls back to looking around by dragging with the right mouse button (untested).
- Effects that are meant to lie on the ground may stand upright; some modded lasers with custom drawing look odd.
- Mech legs don't animate; turrets with fully custom drawing may show an incomplete head.

## Building from source

Requires JDK 17+.

```
./gradlew jar
```

The jar is written to `build/libs/`. Copy it to your Mindustry `mods` folder. Releases are built automatically by GitHub Actions when a `v*` tag is pushed.

## Contributing

Forks and pull requests are welcome. Main files:

- `src/fp/FpMod.java`: toggle, mouse look, lifecycle
- `src/fp/FpRenderer.java`: 3D world, live tops, stacked sprites, effects
- `src/fp/FxBatch.java`: maps the game's 2D draw calls onto 3D planes
- `src/fp/FpInput.java`, `src/fp/FpBuild.java`: movement, shooting and building
- `src/fp/Hud.java`: HUD
- `src/fp/Mouse.java`: Windows cursor capture

## License

MIT, see [LICENSE](LICENSE).
