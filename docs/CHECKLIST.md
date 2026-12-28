# Checklist

| Phase | Content | Status |
|---|---|---|
| 1 | Project, registration, attributes, basic Nemesis, editor | **done** |
| 2 | Brain, perception, decisions, combat states | next |
| 3 | Player behavior profiles | open |
| 4 | Rewards, learning, tactic library | open |
| 5 | Short, medium and long-term memory | open |
| 6 | Unknown mobs and bosses | open |
| 7 | Hunting and tracking, appears in survival worlds | open |
| 8 | Evolution, gear progression, personality | open |
| 9 | Commands, config, multiplayer, performance | open |
| 10 | Integration tests, documentation, final check | open |

## Phase 1

### Done

- [x] Forge project with Gradle wrapper, Forge 47.3.0, official mappings, Java 17
- [x] Entry point and registries for entity, items, sounds, menu and creative tab
- [x] Attributes: 40 health, 2 armor, 4 damage, attack speed like a player, 0.3 speed, 40 blocks sight
- [x] Senses: needs a clear view, searches the last known position, no knowledge through walls
- [x] Fighting: reach measured to the hitbox, pace from the weapon, no hits through walls
- [x] Persistent: no despawning, damaged save data becomes defaults, survives a server restart
- [x] His own model with animations for calm and fighting, glowing eyes, armor and weapons visible
- [x] His own sound events with subtitles, texts in English and German
- [x] Editor on request: name, skin, starter gear, template for new ones
- [x] Automatic tests on four levels, run by GitHub for every push

### Dependencies

Only Forge. JUnit 5 is used for the unit tests and is not part of the jar.

### Possible build problems

- None open. The project compiles without warnings.
- The first build downloads and prepares Forge and Minecraft, which takes a few minutes. Later builds are fast.
- Gradle itself must run on Java 17 to 22. Newer versions of Java are not supported by Gradle 8.8.
- The Forge plugin is limited to versions 6.0 to 6.1. Version 7 needs a different `build.gradle`.

### Files

| File | Purpose |
|---|---|
| `build.gradle`, `settings.gradle`, `gradle.properties` | build, versions, test tasks |
| `gradlew`, `gradlew.bat`, `gradle/wrapper/*` | Gradle wrapper |
| `.github/workflows/build.yml` | builds and tests on GitHub |
| `src/main/java/com/projectnemesis/` | |
| `ProjectNemesis.java` | entry point |
| `registry/ModEntities.java`, `ModItems.java`, `ModSounds.java`, `ModMenus.java`, `ModCreativeTabs.java` | registration |
| `events/ModBusEvents.java` | attributes, network and creative tab at game start |
| `entity/NemesisEntity.java` | the body |
| `entity/AttackTiming.java` | attack speed to pause between swings |
| `entity/ai/NemesisMeleeGoal.java` | chase and attack without knowledge through walls |
| `customization/Appearance.java` | name, color and skin, always valid |
| `customization/SkinSource.java` | understands the text of the skin field |
| `customization/GearTags.java` | saves items with their slot |
| `customization/GearMenu.java` | menu for gear and bag |
| `customization/StarterTemplate.java` | how new ones start, saved with the world |
| `customization/NemesisToolItem.java` | opens the editor |
| `networking/ModNetwork.java`, `OpenEditorPacket.java`, `SaveAppearancePacket.java`, `EditorActionPacket.java` | messages of the editor |
| `client/ClientModEvents.java` | registration on the client |
| `client/NemesisModel.java`, `NemesisPose.java`, `NemesisGlowLayer.java`, `NemesisRenderer.java` | his look |
| `client/SkinnedNemesisModel.java`, `SkinLoader.java` | player skins |
| `client/screen/NemesisEditorScreen.java`, `GearScreen.java` | editor and gear window |
| `src/main/resources/` | |
| `META-INF/mods.toml`, `pack.mcmeta`, `logo.png` | description for Forge |
| `assets/projectnemesis/` | textures, item models, sounds, texts |
| `data/projectnemesis/loot_tables/entities/nemesis.json` | defeated by a player, he drops an echo shard with a chance of 25 % |
| `src/test/java/com/projectnemesis/` | unit tests: `AttackTimingTest`, `AppearanceTest`, `SkinSourceTest`, `ResourcesTest` |
| `src/gametest/java/com/projectnemesis/gametest/` | world tests: `BodyTests`, `SaveTests`, `EditorTests`, helper `Arena`, client test `PhotoClient` |
| `src/gametest/resources/.../arena.nbt` | the test arena |
| `tools/make_textures.py`, `make_test_arena.py` | create textures and arena |
| `tools/server-test.sh`, `gametest-server.properties`, `photo-options.txt` | test on a real server, test settings |

### Try it yourself

- [ ] Creative: place him with the egg, look at him from all sides, by day and by night
- [ ] Right-click with the Nemesis Tool, set a name, your own skin and some gear, save
- [ ] "Use for new ones", then place another one: same name, skin and gear
- [ ] Switch to survival at a distance: you hear that he found you, his eyes flare up, he comes
- [ ] Walk away (he catches you), then sprint away (you escape)
- [ ] Break his line of sight around a corner: he checks the spot and stops there
- [ ] Drop a better sword in front of him, he takes it
- [ ] Let a mob from another mod attack him, he fights back
- [ ] Leave the world and come back: he is still there with everything
- [ ] Defeat him: he drops his gear and his bag
