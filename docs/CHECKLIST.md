# Checklist

Everything is built, there are no phases left. The first table is what the tests check on GitHub for every push, the second one is
what only a person can judge.

## Tested automatically

| What | Where |
|---|---|
| He is a player: size, health, reach, survival mode, name in the player list | `BodyTests`, `PhotoClient` |
| Walking, sprinting and jumping at the speed of a player, falling hurts, hits push him back | `BodyTests`, `FightTest` |
| Never hits from more than 3 blocks, measured from his eyes, from where the other sees him, and on the screen of a real client | `BodyTests`, `PhotoClient` |
| Only the sounds of a player | `PhotoClient` |
| Comes from 300 blocks away through land nobody else keeps loaded | `BodyTests` |
| Finds players in hills, forests, caves and on towers of a normal world | `WildTests` |
| Goes around walls, digs into closed rooms, opens doors, bridges lava, climbs towers, also in the sea | `BodyTests` |
| Swims with the sprint key and comes up to breathe | `BodyTests` |
| Follows into the Nether | `LifeTests` |
| Beats zombies, skeletons, a vindicator, and measures how they fight | `BrainTests` |
| Mobs without attack values stay unknown, bosses are recognized | `BrainTests` |
| Fights, notices habits, copies the player, practices, saves all of it | `BrainTests` |
| Is better after practicing than before, against players and bosses | `ProofTests` |
| Remembers how dangerous somebody really was, so he does not practice against somebody weaker | `MemoryTest` |
| Network, learning rule, rewards, simulator against the numbers of the game | `NetworkTest`, `FightTest`, `LearningTest` |
| Several players are never mixed up, bosses are remembered, damaged data does not stop anything | `MemoryTest` |
| Dies, drops only what he has collected, comes back with his memory | `LifeTests` |
| Leaves with the last player, goes on where he was | `LifeTests`, `server-test.sh` |
| Brings the same gear as his prey, and an axe against somebody who hides behind a shield | `LifeTests`, `PhotoClient` |
| Eats, picks up only what helps him | `BodyTests` |
| Players can sleep although he does not | `LifeTests` |
| Can hurt players where `pvp=false` | `BodyTests` |
| Erasing him deletes his files | `LifeTests` |
| Editor: name, color, skin from a file, HTML code and a real player, gear, template, rights | `EditorTests`, `PhotoClient` |
| All buttons fit in English and German | `PhotoClient` |
| The finished jar on a real Forge server, with a restart and without an error in the log | `server-test.sh` |

## To try yourself

- [ ] Call him in your own world with your usual mods and fight him three times. Is the third fight harder than the first?
- [ ] Look at **Brain** in the editor after each fight. Do the habits describe how you play?
- [ ] Set him on a boss you have trouble with, from vanilla or another mod.
- [ ] Is NORMAL right for you? Otherwise change `difficulty` in the settings.
- [ ] Play with friends on a server: everybody sees the same name and skin.

## Known limits

- He does not mine, craft or trade to get better gear. He copies yours, uses what you give him and picks up better things.
- He does not use ender pearls, boats, elytra, beds or crystals as weapons.
- He has to hold his breath: a room more than about 20 blocks below the surface of the sea is out of his reach.
- Attacks he has never seen, like the sonic boom of a Warden, hit him at least once. Practice does not include special effects of
  modded bosses, only damage, reach, rhythm, projectiles, area attacks and speed.
- On a server he counts as a player and takes one place.
- If the server is busy, he practices more slowly.
