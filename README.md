# Project Nemesis

A rival for Minecraft **1.20.1** with **Forge 47**. When the mod is finished, he will watch how you fight, remember it across
deaths and restarts, and adapt.

**Status: phase 1 of 10.** Nemesis exists, hunts by sight, fights and keeps his gear. He does not learn yet, that starts
in phase 2. See the [checklist](docs/CHECKLIST.md) and the [architecture](docs/ARCHITECTURE.md).

## Install

Put `projectnemesis-forge-1.20.1-<version>.jar` into the `mods` folder. On a server, the server and every player need it.
Nothing else is required.

## What he does

- Goes for every player he can see within 40 blocks. Walls hide you. If you get out of sight, he checks where he last saw
  you and gives up if you are gone.
- Catches you when you walk, loses you when you sprint.
- Fights back against anything that attacks him, including mobs from other mods.
- Hits as fast as his weapon allows: a sword is quick, an axe is slow.
- Picks up better weapons and armor, and ignores everything else. He opens and closes wooden doors.
- Never despawns. On peaceful he stays and leaves you alone.
- Drops everything he wears and carries when he dies.

His eyes smoulder while he is calm and flare up when he has found you.

## Make him yours

Everything is in the creative tab **Project Nemesis**.

1. Place him with the **Nemesis Spawn Egg**.
2. Right-click him with the **Nemesis Tool**. This needs creative mode or operator rights.
3. Change what you like:
   - **Name** and its color, with or without a name tag above his head.
   - **Skin**: a player name, a link to a picture, HTML code with `<img src="...">`, an embedded picture, or `file:name.png`
     from the folder `nemesisskins`. Leave it empty for his own look.
   - **Gear**: armor, weapon, off hand and 27 slots for whatever he should carry.
4. **Use for new ones** makes every new Nemesis in this world start with this name, skin and gear.

Commands work as well: `/summon projectnemesis:nemesis ~ ~ ~ {Nemesis:{Skin:"Notch"}}`

He does not appear in survival worlds by himself yet. That comes with the hunting system in phase 7.

## Build and test

Java 17 is needed, Gradle downloads the rest.

| Command | Result |
|---|---|
| `./gradlew build` | the jar in `build/libs`, after the unit tests |
| `./gradlew runClient` | Minecraft with the mod |
| `./gradlew runGameTestServer` | tests inside a running world |
| `./gradlew runPhotoClient` | plays through the editor, screenshots in `run-photo` |
| `tools/server-test.sh build/libs/*.jar` | tests the finished jar on a real Forge server |

GitHub does all of this for every push. The jar and the screenshots end up on the branch `test-results`.
