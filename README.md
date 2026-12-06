# ChopChop

Cartoon voxel dismemberment for Minecraft Java **26.2 / 26.3** (Fabric). Hits tear small chunks out of the body,
meat shows under the skin, swords and axes cut off limbs, funny bones stick out of the stumps, and severed parts
fall to the ground. The server decides the wounds, so every client nearby sees the same thing.

By default the mode is **visual only**: gameplay does not change.

## Ways to run

| Server                         | Client              | What you need                                                  |
|--------------------------------|---------------------|----------------------------------------------------------------|
| Fabric (dedicated)             | Fabric + ChopChop   | `chopchop-<version>.jar` in `mods` of the server and clients   |
| Paper                          | Fabric + ChopChop   | `chopchop-paper-<version>.jar` in `plugins` of the server      |
| Singleplayer / LAN             | Fabric + ChopChop   | the mod only: the integrated server works as a Fabric server   |

The Fabric server and the Paper plugin are two backends of the same protocol. Wound rules, body profiles and the
protocol are shared code in `src/shared`, compiled into both the mod and the plugin.

Clients without the mod play on such a server as usual and see nothing. A client with the mod on a server without
ChopChop draws nothing.

Build: `gradlew buildAll` → `build/libs/` (the mod for 26.2 and 26.3, and the plugin).
Checks: `gradlew test` (core), `gradlew runClientGameTest` (the whole game, screenshots in
`build/run/clientGameTest/screenshots`). `gradlew runClientGameTest -Pemf=<pack.zip>` runs it with Entity Model
Features, Entity Texture Features and the given resource pack (e.g. Fresh Animations).
Against a live Paper: run Paper with the plugin so that the console is read from a file
(`tail -f cmd.txt | java -jar paper.jar nogui`), then
`gradlew runClientGameTest -PpaperPort=<port> -PpaperConsole=<path to cmd.txt>` — the client connects, hits are
dealt with `/damage ... by @p`, and zombie wounds, severing and player wounds are checked.

## Dependencies

| | required | optional |
|---|---|---|
| Fabric Loader, Fabric API | ✔ | |
| Cloth Config (+ Mod Menu) | | settings screen; without it, the file `config/chopchop-client.json` |
| ModelInteractions | | compatible: wounds follow the parts it pulls; a part severed whole (head, arm from the shoulder) can't be grabbed |
| Entity Model Features (+ Fresh Animations and other EMF packs) | | compatible: wounds, cuts and severed parts follow the pack's models |

The Paper plugin is built against Paper API 1.21.4 (like the VRCamera plugin) and runs on Paper of the same
Minecraft version as the clients.

## How it works

### The server decides, the client draws

1. The server sees the damage the game **actually dealt**: Fabric — a mixin on `LivingEntity.hurtServer`
   (returned `true` and health/absorption dropped after armor); Paper — `EntityDamageEvent` at `MONITOR` ignoring
   cancelled, applied on the next tick if the target really lost health. Shield, invulnerability, cancellation by
   another plugin, armor absorbing everything — no wounds.
2. The hit point is searched on the profile's rest pose (see below); the rules (`WoundEngine`) carve out voxels and
   maybe sever a segment.
3. Everyone who sees the entity (and the entity itself, if it is a player) gets `S_EVENT` (particles and sound) and
   `S_STATE` (the entity's whole state). The state replaces the previous one, so desync never accumulates.
4. Start of tracking (`EntityTrackingEvents` / `PlayerTrackEntityEvent`), join, world change, respawn — the state is
   sent again. As in VRCamera: one plugin channel `chopchop:sync`, raw bytes without a wrapper, `C_HELLO` with the
   version.

### Body profiles (`src/shared/resources/chopchop/profiles`)

Data, not code: parts (model part name, parent, rest pivot and rotation, box, voxel grid), overlays (sleeves,
jacket, hat), the hand (`hand`), sever segments (`cut` — a voxel row, `durability`), material (`meat` / `bone`),
the size of the bone in the stump. Built in: `cow` (cow, mooshroom), `sheep`, `creeper`, `enderman`, `iron_golem` (metal inside, no blood), `villager` (villager, wandering trader; crossed arms are one part and can't be severed), `witch`, `illager` (pillager, vindicator, evoker, illusioner; separate arms), `zombie_villager`, `spider` (spider, cave spider; all eight legs are severed whole), `chicken`, `wolf`, `cat` (cat, ocelot), `fox`, wounds only without limbs — `slime`, `ghast`, `blaze` (the head flies off; these three have no corpse — the slime splits, the ghast and blaze fly, `corpse: false` in the profile), `horse` (horse, donkey, mule, zombie horse; `skeleton_horse` — bone), `player`, `zombie` (arms stretched forward, as the game draws them),
`humanoid` (piglins), `skeleton` (skeleton, stray, bogged, wither skeleton; bone inside, no blood), `pig` (quadruped, rotated body).

The profile's head is the `head` part, or the one named in the `head` field (the wolf's head cubes lie deeper, in `real_head`). Parts without cubes that only hold others are `woundable: false`.

An entity without a profile gets no wounds at all — there is no "universal humanoid". The server can reassign or
disable a type: `entityProfiles` in `config/chopchop-server.json` / `entity-profiles` in `config.yml`.

### Rendering: the skin really disappears

A mixin on `ModelPart.Cube.compile`: the cube of a wounded part is drawn anew — every face is sliced into one cell
per texel, and a cell over a missing voxel **is not drawn**. The walls and floor of a wound are meat faces between
intact and missing voxels; the cut face of a stump is made the same way. Everything is in the part's space, so
wounds move with the animation (walking, attacking, swimming, crouching). Meat and bones have their own textures;
they are collected and written into their own buffers in the same `ModelFeatureRenderer` pass.

| What | How |
|---|---|
| Overlays (sleeves, jacket, hat, the drowned's outer layer) | the same holes, no meat |
| Armor | only what is severed disappears; a skin cut doesn't hole the armor |
| Item in a severed hand | not drawn (3rd person — `ItemInHandLayer`, 1st — the whole arm) |
| Slim arms | the grid is laid over the part's own cube, normalized |
| Babies, `scale` | normalized to the cube; the server accounts for `getScale()` |
| Invisible | no body — no wounds; translucent (spectator) — holes without meat |
| Glowing (outline) | outline with holes, meat doesn't go into the outline |
| First-person arms | wounds and meat are visible; a severed arm is not drawn |
| Severed parts | a copy of the segment at the moment of the hit (skin, earlier wounds, cut, bone), falls and disappears after N seconds, client only |
| Entity Model Features models | the pack's cubes are mapped onto the profile's part through the pack's rest pose: holes, cuts and stumps land where they do on the vanilla model |

**Not supported:** Customizable Player Models, Figura and any custom renderers that don't draw vanilla
`ModelPart`s: such models show no wounds (the server still counts them). Models of mods without a profile — no
wounds.

### Where the hit landed (the main engineering problem)

Neither the attack packet nor the damage event contains a point on the animated arm — the server knows nothing
about animation.

- **Arrows, tridents:** a ray along the projectile's path (position and velocity at impact), through the voxel grid.
- **Melee:** a ray from the attacker's eyes along the view (player) or towards the target's center (mob), over the
  reach distance; if the ray missed the model (a hit on the hitbox), the part nearest to the ray is taken.
- **Everything else** (explosions, falling, fire): `otherSources: skip` (default) or `coarse` — a ray from the
  source; for falls, into the legs.

The point is searched on the profile's rest pose, rotated like the entity (`yBodyRot`, scale, tilt when swimming
and flying with elytra). It's an approximation: the server doesn't see the arm's swing in the animation. The ray
walks the voxels and stops at the first intact one, so hitting the same spot again deepens the wound, and a hit on
an already severed segment doesn't find it and doesn't sever it twice.

**Hitting the model.** On a server with ChopChop the client's crosshair finds a body by its model too, not only by
its hitbox: a zombie's outstretched arms stick out of its box, and now they can be hit. The check runs right after
vanilla target picking, only if that found no entity, and only for bodies within reach (cheap). The hit goes as a
normal packet: the server accepts it while the target's hitbox is within reach with the vanilla margin, and finds
the arm with the same ray over the rest pose.

**Animated hit.** The client remembers the pose in which it just drew each body within 8 blocks (a matrix per part
— cheap) and searches for the voxel under the crosshair on it: a swinging arm is hit where it is drawn. Before the
attack packet the client sends `C_AIM` (entity, part, voxel, hit and cut direction). The server (Fabric and Paper)
takes it only for the same target and only within 2 ticks, and checks it (`AimCheck`): the voxel exists and isn't
carved out, lies within reach on the rest pose (+1 block for animation), and no farther than 0.9 blocks from the
view ray. Otherwise — a ray over the rest pose, as before. A cheater can only pick another spot of the same body
near the crosshair: that gives no damage, no reach and no other target — vanilla checks the hit itself.

### Severing

Segments are set by a voxel row: a hit below the middle of the arm goes to the `lower` segment (the hand with the
forearm falls off), above it to `upper` (almost the whole arm falls off). Severed = everything below the cut row,
so the lower segments go with the upper one. A segment accumulates damage × weapon multiplier; when `durability` is
reached, it triggers with chance `severChance` and only for a single hit stronger than `minSeverDamage` — not on
every hit. Only swords and axes sever (by default), the head — never (`heads: false`).

**Hit strength.** A segment accumulates damage × weapon multiplier × `1 + (damage − minSeverDamage) × severHeavyBonus`,
and the sever chance grows by `severChancePerDamage` for each point of damage above `minSeverDamage` (up to 0.95).

**Finishing blow.** A zombie dies in 3–4 hits, before a limb "wears out". So a sword or axe hit that kills severs
what it hit with chance `lethalSeverChance` (0.6) regardless of durability, the head with chance
`lethalHeadChance` (0.45). The finishing blow's full damage is taken, not the remaining health. A heavy hit to the
head counts as `1 + damage / headHitDamage` hits (8): an axe dealing 9 damage counts as two.

**Healing.** A player under Regeneration heals once a second: `regenerationVoxels` (6) wound voxels close, and
`regenerationRows` (1) rows of a severed part grow back, legs first, then arms. Each effect level adds as much again.
A golden apple (Regeneration II for a couple of seconds) closes wounds and returns part of a limb; an enchanted one
almost the whole body. The head doesn't grow back. Turned off with `regeneration: false`. No new packets: clients
get the usual state.

**Player head.** A player loses their head only when they have no more than `playerHeadHealth` (0.3) of their
health left after the hit, or from the killing blow. Hits before that count, but the head holds. 0 — off. Mobs are
not affected.

### Head and legs

- **The head** flies off after three chopping hits (sword/axe) to the head itself — a hit counter in the profile
  (`hits: 3`), with no chance or damage threshold. Mobs look where they're hit, so a zombie with a sword chops into
  the head when it looks you in the eyes.
- Without a head a **player** stands for `headlessPlayerSeconds` (2 s) with no control and drops dead; a **mob**
  runs around blindly for `headlessSeconds` (3 s) and dies. The kill is credited to whoever severed the head.
- **Camera in the head**: a player whose head was cut off has the camera fly inside it; the head tumbles, bounces
  with a "pop", lands upright and turns to face its body. The death screen waits `headCamSeconds` (5 s).
  The head in the world is visible to everyone, a little fountain of blood spurts from the neck, and the body has
  a meat stump with a bone.
- **Kill-cam** for whoever severed the head: for `killCamSeconds` (2.5 s) the camera smoothly leaves the eyes,
  circles the flying head (the body and the player themselves in frame), doesn't pass through walls, and returns.
  Control isn't taken away, only the camera moves. The server sends the attacker's id in the sever event.
  If there are monsters targeting the player nearby (`killCamThreatRadius`, 8 blocks): `killCamThreats: skip` — the
  kill-cam doesn't start (default), `freeze` — they freeze for the camera's duration (Fabric: AI is turned off and
  back on, Paper: `setAware(false)`), `ignore` — it starts anyway.
- **Cuts**: a sword or axe cuts a scar strip across the swing (its length grows with damage); blunt weapons and
  arrows make round dents, now bigger.
- **Depth and side**: an axe cuts `axeExtraDepth` (1) voxel deeper than a sword. A wound deepens only from the side
  of the hit and never comes out on the opposite face of the part: a hit to the chest doesn't open the back. Before,
  parts 4 voxels thick got pierced through by repeated hits — hence "I hit the front, and the hole is in the back".
- **Disarming** (`disarmMobs`): a mob that loses the arm holding an item loses the item (`disarmDrops` — it drops on
  the ground, otherwise it vanishes, so gear can't be farmed). A skeleton without its bow arm doesn't shoot and
  doesn't pick the bow back up; a mob without both arms doesn't attack. Fabric: mixins on
  `doHurtTarget`/`wantsToPickUp`; Paper: cancelling `EntityDamageByEntityEvent`, `EntityShootBowEvent`,
  `EntityPickupItemEvent`. Players are not affected.
- **Corpses** (`corpseSeconds`, 18 s): a dead mob with a profile stays for clients with the mod as a body with all
  its wounds — it topples from the last hit (direction and randomness come from the server in one `S_CORPSE`
  message, the same for all clients) and bounces. For the first 3 seconds the body is simulated every tick: with no
  support under it, it falls, and if its middle (the main weight) hangs over an edge, it slides there and falls.
  Then it falls asleep and only checks the block under itself twice a second (broken — it falls); an explosion
  nearby throws it again. It disappears unnoticed: when the time is up and the player isn't looking (or is far
  away), or at once when the chunk unloads; it sinks into the ground only if it's been looked at for three times
  the time limit. The server removes the entity as usual, the client keeps it: no death puff, and the crosshair and
  pushes go through the body. The same on Fabric and Paper.
  **Players** (`playerCorpses`): a player respawns under the same id, so their body is a copy outside the world: the
  same profile (skin, clothing layers), armor and items in hand, all wounds at the moment of death, and a severed
  head too (the body lies with a neck stump, the head separately).
  **Corpses can be cut further**: a click on a lying body (the crosshair finds it by its drawn pose, the block behind
  it isn't broken) goes to the server as a `C_CUT` message. The server remembers every body (a copy of its wounds at
  death, place, time limit), checks distance, cooldown (8 ticks) and that there's still room on the body, cuts with
  the weapon in hand, and every hit counts as a finishing blow — limbs and heads fly off readily and fall in pieces
  as in combat. Everyone with the mod nearby sees the result. This is visual only: no damage, no drops, no kill-cam.
  While the real player lies dead, only the copy is drawn; the copy follows them (knockback from the hit) and takes
  their last wounds (on Paper they arrive a tick after death). No name tag is drawn over the body.
- **Explosions** tear out pieces bigger and deeper than a hit: `explosionWoundDepth` (2), `explosionWoundScale`
  (1.6), up to `explosionCarvedShare` (0.6) of a part.
- **Explosions** (TNT, creeper, bed): rays from the blast point tear the side of the body facing it; above
  `explosionSeverDamage`, limbs on the blast side are torn off and fly away from the body — the closer, the likelier
  and the more is torn off; the head only by a very close blast.
  A player killed by an explosion always loses their head (`explosionDeathTakesHead`): it flies away from the blast
  point with a random deviation, the camera inside, and the death screen waits (even if it came before the head — the
  explosion kills inside the damage).
- **Both legs** (`legless`): `crawl` — the player crawls in the vanilla pose (low hitbox, crawling animation,
  visible to everyone without the mod); a mob lies down on its belly and (`leglessMobs: lie`, default) lies still
  with AI off — doesn't walk, doesn't attack, only follows the nearest player with its head (Fabric: the AI step is
  skipped by a mixin, nothing is written to NBT; Paper: `setAware(false)`, restored on unload, healing and plugin
  disable). `leglessMobs: crawl` — it crawls after its target more slowly (`crawlSpeed`). One hit takes the head of
  a lying mob (`leglessHeadHits`). Hits are counted on the lying body;
  `protect` — the last leg can't be severed; `none` — nothing happens.

### Recovery

- A player's wounds reset on respawn after death. While the player is dead, the body stays wounded.
- Reconnecting doesn't heal: the server remembers wounds by UUID while it runs.
- `persistPlayers` — player wounds survive a restart (Fabric: `<world>/chopchop-wounds.json`, Paper: the player's PDC).
- Mobs: wounds live while the mob is loaded; a chunk unload or dimension change — the mob is whole again.
- Severed pieces are client cosmetics: they lie for `debrisSeconds` (18) and disappear when nobody looks at them or
  the chunk unloads (they fade out over 2 s only if they've been looked at for three times the time limit). Like
  bodies, they fall asleep on the ground, fall if the block under them is removed, and scatter from an explosion
  nearby.
- Meat in a wound gets darker with depth: the surface and two darker shades, no more.
- **Skeleton inside** (`skeletonInside`): players, zombies and piglins have the bones of the vanilla skeleton inside
  — a skull under a layer of meat in the head, ribs and spine in the chest, arm and leg bones. A deep wound shows them
  with the skeleton texture of the current resource pack; where the texture is transparent (between the ribs), there's
  meat. The skull "peels" in patches: about a quarter of its voxels are meat anyway. Set in the profile (`skeleton`:
  bone cube, texture cube, UV, `patchy`).
  The stump of such a limb shows its real skeleton bone (a 2×2 textured column), not a cartoon one; the cartoon bone
  remains for bodies without a skeleton inside (pigs). There is one bone at the neck — in the stump on the body: for
  bodies with a skeleton it's the spine (the middle 2×2 column of the bone the head sat on), for the rest a cartoon
  one; a flying head has no bone of its own. Horses, donkeys and mules have a skeleton horse's skeleton inside
  (`horse_skeleton.png`).
- **Limp bodies**: a corpse's joints (head, arms, legs, all four legs for quadrupeds) are damped springs. They go
  limp into a pose from a seed (the same on all clients), and hitting the ground, falling and explosions shake them.
  The body is checked against blocks along its whole length and shoulder width; a stuck one (a block placed into it,
  fell into a gap) is pushed out to a free spot nearby, and if there's none, it's raised, leaning on the wall.
  A player stepping on a piece kicks it (`debrisKick`).

## API for other mods

Your own combat mod (swings, parrying) can sever the right limb at the right place and leave wounds of the right
shape: `ru.deelter.chopchop.api.ChopChopApi` (Fabric) and `ru.deelter.chopchop.paper.api.ChopChopApi` (Paper).
Details — [API.md](API.md).

## Settings

Server (`config/chopchop-server.json`, Paper — `plugins/ChopChop/config.yml`): wound chance, radius (base, per point
of damage, maximum), depth, carved share, sever chance and durability, minimum damage to sever, weapon multipliers
(`sword`, `axe`, `trident`, `arrow`, `blunt`, `other`), `otherSources`, `persistPlayers`, profiles for types.

Client (`config/chopchop-client.json` or the Cloth Config screen): whether to draw wounds, blood particles (off by default, and the fountains from stumps with them) and their amount, sounds and
volume, falling pieces and their time, bones, wounds on your own arms, hiding items, distance.

Paper: `/chopchop reload | stats | heal [player]` (permission `chopchop.admin`), `/chopchop sever <player> <part|legs> [0..1]` — sever a part or both legs, with tab completion (permission `chopchop.sever`, operators by default).

## Gameplay mode (design, not in the MVP)

Everything is visual for now. A proposed optional mode and its cost:

| What | How to do it | Cost |
|---|---|---|
| No arm — can't use an item | a server check in `ServerGamePacketListenerImpl` on use item / use item on / attack, by side: `mainArm` gives the right/left arm → main/offhand | medium: many input paths, each with its own packet |
| The item drops once | on severing, the server throws out the **selected hotbar slot** or offhand via `Inventory.removeItem` + `drop`, with a "dropped already" flag in the part's state, never on the client | medium; only a server operation checking the stack is still there rules out duplicates |
| Can't pick it back up | block `setItemInHand`/pickup into the severed hand's slot: hotbar slot change, `F` swap, inventory clicks (`AbstractContainerMenu.clicked` with SWAP/QUICK_MOVE/PICKUP), shift-click, drag, pickup from the ground | **high**: a dozen paths, each a source of dupes/desync |
| Mining with the offhand | vanilla doesn't mine with the offhand: speed, durability, enchantments, attack cooldown, animation — all from the main hand. The "main hand" would have to be swapped on server and client | **very high**, breaks compatibility; not recommended |
| Legs | slowness via a `MOVEMENT_SPEED` attribute modifier | low |

Recommendation: if done at all, a "without an arm you can't **attack or use** with that arm" mode + a single item
drop on severing, with no inventory restrictions and no offhand mining. Death and respawn already reset the state;
on reconnect the server sends the same state and doesn't touch items.

## Known limitations

- Melee hits use the profile's rest pose, not the client's animation frame.
- You can't see your own severed limbs falling in first person (the player's body isn't drawn in 1st person).
- A headless player can't walk for 2 seconds, but attack/use clicks aren't blocked.
- Paper: an old `config.yml` with an explicit `heads: false` stays as it is — new keys take their default values.
- An item at the eye (spyglass) in a player's severed hand is drawn — `PlayerItemInHandLayer` has its own path.
- Arbitrary cuts at any angle are future work; for now only predefined cut rows along the y axis.
