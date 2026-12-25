# Data packs, tags and the library folder

English · [简体中文](DATAPACKS.zh-CN.md)

> **Pre-release:** data-pack formats, folder layouts and tag ids may still change
> between versions. Check this page again after you update.

## The library folder

Every server reads `<game>/folkways/` as one more data pack. The pack is called
"Folkways library folder" and is always on. Its files load under the `local`
namespace, so they never clash with ids from other data packs. Each kind of file
goes on its own *shelf*:

| Shelf | Folder | Same thing in a data pack | Contents |
|---|---|---|---|
| `pattern` | `<game>/folkways/pattern/` | `data/<ns>/folkways/pattern/` | Starlark building patterns (`.star`) |
| `district` | `<game>/folkways/district/` | `data/<ns>/folkways/district/` | Starlark district kinds (`.star`) |
| `piece` | `<game>/folkways/piece/` | `data/<ns>/folkways/piece/` | Structure pieces that patterns stamp (`.nbt`) |
| `blueprint` | `<game>/folkways/blueprint/` | `data/<ns>/folkways/blueprint/` | Whole buildings, placed from the **Blueprints** page (`.nbt`) |
| `resident_model` | `<game>/folkways/resident_model/` | `data/<ns>/folkways/resident_model/` | Bedrock-format resident models |
| `resident_skin` | `<game>/folkways/resident_skin/` | `data/<ns>/folkways/resident_skin/` | Player-layout skins (`.png`) |

- Folders may be nested. A file's id is its path inside the shelf without the
  suffix. For example, `<game>/folkways/blueprint/farm/barn.nbt` becomes
  `local:blueprint/farm/barn`.
- File names may use any characters, including uppercase letters, spaces and
  Chinese. Resource ids only allow `a-z 0-9 _ - .`, so Folkways stores other names
  internally in an encoded form beginning with `__utf8_`. Books and pickers still
  show the original name. Names that are already lowercase are unchanged.
- The shelf folders are created on start. Run `/reload` after changing files.
- `/folkways library` (operators) prints the folder path; click it to open the
  folder. For each shelf it then lists how many entries loaded from each pack,
  and every file that was rejected, with the reason.

### What the player's own folder adds

A player's client reads its own `<game>/folkways/` too, but only for building:

- **Patterns and pieces:** the player's own copies are added to what the server
  offers. If one has the same id as the server's, the player's copy wins.
- **Blueprints:** they appear under **Your folder** on the **Blueprints** page and are
  uploaded when placed. Sharing a client file creates a managed copy on the server. The limit is 2 MiB per file.
- **Resident models and skins come from the server only.** The client keeps what
  the server sent in `<game>/folkways/.cache/resident_models/`. Do not edit that
  cache.

### Shelf rules and limits

**`pattern`** (`.star`)
- A pattern defines `draw(site)`. A file with no `draw` is a library that other patterns can `load()`, for example
  `load("folkways_vanilla:materials.star", "NAME")`; the standard modules `@std//math` and `@std//text` load too.
- A pattern may define `on_built(b)` to register ordinary blocks and facilities around the finished building
  (`b.lot` gives the marked ground; a cell labelled `card` carries a created facility's card).
- Missing block IDs are reported when drawing and are not built.
- A pattern may also set `knobs`, `lang`, `accepts` (for example `["zone"]` or
  `["path"]`), `phases`, `capture`, `detail` and `grain`. `detail = "bits"` needs
  the Chisels & Bits integration in Core. Vanilla ships patterns such as
  `folkways_vanilla:pavilion` in the built-in `mod/folkways_vanilla:chiselsandbits` pack.
- Path patterns can declare `way_limits` (minimum length, grade, bridge approaches, fords) to guide district planning.
- `mounts` lists the surfaces a pattern can hang from: `"floor"` (default), `"wall"` and `"ceiling"`. The body is
  drawn upright; `site.mount`, `site.anchors` and `site.normal` describe the mount, and Vanilla's `house_kit.star`
  provides `attach()` for supports. A mounted draft must connect to its mounting blocks.
- Loading and drawing are capped in steps, time (`blueprints.drawSeconds`) and memory, drafts in size
  (`blueprints.maxBuildCells`, `blueprints.maxBlueprintVolume`), and the pattern source sent to each player in size.
- `folkways_vanilla:house_generator` is the house generator. It reuses `house_kit.star`, `site.rand`/`site.pick` and `piece`/`variants` to compose roof, wing, porch, facade and detail units, and draws the existing house-kit residential styles `timber`, `jp`, `med`, `hui`, `nordic`, `desert` and `tropical` with their own palettes (no new blocks or assets). Its minimal unit catalog and whole-number weights live in `data/<ns>/folkways/house_generator/config.json`, reloaded on `/reload`. The shipped default is the conservative baseline tier (only baseline units weigh 1). `style` names the default style and the optional `styles` object may give any supported style its own `units` override; a style without one uses the top-level `units`. New residential `home`/`small_home` lots on level ground take it through the district kind's `generators` map and draw the district's style; manual placement previews offer a style picker, a seed reroll and per-slot unit overrides. A confirmed house freezes: its confirmed blueprint stands as built, and a frozen record (order or building id, style, seed, pattern module version, settings fingerprint, slot selection and overrides) is kept in the colony's `folkways_core:houses` bag so later config or pattern reloads and ordinary construction cannot reshape it. Old lots, fixed roles (shop, tavern, well), styles outside the whitelist and local mounted lots are not migrated or redrawn, and fixed blueprints, captured buildings, old houses and roads are unchanged. It registers no buildings, blocks, containers, items or entities.
- [CONTRIBUTING.md](CONTRIBUTING.md#translations-and-patterns) explains how patterns
  translate their own words.

**`district`** (`.star`)
- Server-side district kinds declare a layer (`base` or `right_of_way`), knobs, lot and street parameters,
  role-to-pattern templates, crossing patterns and a layout, which assigns roles with `place(role, per = N)` and
  weighted `fill(weights)`.
- District copies may set `pattern_namespace` to resolve relative pattern names in the original pack.
- A right of way whose `pattern` accepts a path is drawn along the centre lines of its painted band, with the band's
  width passed to the knob named by `breadth`. `bridge` and `bridge_knobs` choose the pattern over water or gaps,
  `fixed` passes constant knob values and `requires` lists the mods the kind needs. Linear kinds may set
  `network = False` for barriers such as walls; their `crossings` (a `street` crossing, or `"self"` to draw it
  themselves) say how roads pass.
- A base kind may name a `street` pattern, and set `mounted_roles`, `mounted_lots` and `mounted_streets` for walls
  and ceilings, `grading` for lots too steep to build on, and the lot parameter `irregularity`. Vanilla's defaults
  are its `district_*` patterns.
- A base kind may instead declare `field = "namespace:zone_kind"`: one zone facility over the painted floor, with
  matching knobs as its parameters, optionally fenced by a `fence` pattern with a `street` gate crossing.
- A field kind may offer a `fence` choice knob whose options are the ids of the patterns that draw its outline;
  `folkways_core:none` leaves the field open, with no outline and no gates. A kind without the knob, and a district
  painted before the knob existed, use the kind's own `fence` pattern. The farm kind offers
  `folkways_vanilla:district_field_fence`, `folkways_vanilla:district_field_wall` and `folkways_core:none`.
- Vanilla provides residential, farm, forestry, road, wall, clearing and (with Create) railway kinds.
- Building patterns can declare a static `footprint(width=(a,b), depth=(c,d), front="street")`
  and mark their entrance with the label `entry`.
- A base kind may declare `generators = {"home": "house_generator", ...}` to draw new level-ground lots of those roles with a house generator instead of the role's fixed pattern; fixed roles and older or mounted lots keep their patterns.

**`subarea_kind`** (`.json`)
- Subarea states live at `data/<ns>/folkways/subarea_kind/<name>.json` (id `<ns>:<name>`), load on world start and `/reload`, and are reported in `SubareaKindConfigs.diagnostics()` when skipped. A file must name a `parent_facility`, a `parent_category`, or both: a facility's own states replace the category's candidates, and a category's states apply only when the facility declares none. `schema_version` (optional, default 1) must be 1, `label` is required, and unknown top-level keys reject the file.
- Optional fields: `icon`, `role` (parcel role applied with the state), `settings` (plain values merged into the subarea's settings), `area_rule`, `rectangle_only` (default false), `build`, and `current_style` (`profile`, up to eight `metrics`, and an optional expected `style` id used to mark a built structure that is still missing).
- `area_rule` counts ground columns: `min_cells` (default 0), `max_cells` (default 0, meaning no upper bound) and `auto_split` (default false). With `auto_split` true, ground over `max_cells` is split into four-neighbour connected pieces, each within `min_cells`–`max_cells`; the first piece keeps the original subarea id, the rest become new `subarea-N` ids, every piece takes the same state, and the change is refused whole when no such split exists or the unified limit of 64 subareas per owner would be passed. The district itself may hold at most `districts.maxDistrictCells` ground columns (default 4096); a state on a larger district is refused with `zone_too_large` and nothing is written or truncated.
- `rectangle_only` true accepts only a subarea whose ground columns fill their bounding rectangle completely; a hole, missing corner or L-shape is refused with `not_rectangle`.
- `build` names a `structure` and optional string `parameters`, handed to the planner registered for that structure in code. `folkways_vanilla:shed_frame` is the only shipped planner: oak log posts stand on the perimeter every `post_spacing` cells (corners and far edges always included) and rise `post_height` blocks from the ground's column top, and a roof sits at ground + 1 + `roof_height` with an oak plank border and glass inside. All parameters default to 5 and must be positive integers with `post_height <= roof_height`. All columns must share one ground height, and every planned cell must be loaded air; otherwise the state is refused whole and nothing is written, filed or changed in the world. Orders are filed only after the state is written, named `subarea:<district>:<subarea>` (or a UUID-based fallback when longer than 64 characters). A state naming a structure with no registered planner writes the state without filing an order.
- The shipped states are `farm.field`, `farm.garden` (at most 95 columns, auto-split), `farm.shed` (`rectangle_only`, `shed_frame`) and `farm.storage`.
- Painting a farm district builds its outline alone; the ground is worked subarea by subarea. In Creative, a painter who asked for work to be finished at once has a farm subarea's ground tilled, sown and watered as its state is set; otherwise residents work it. Ground a farm leaves undivided is not worked at all: residents farm explicit subareas only.
- A zone held under the book takes subareas the same way, from the Subareas control on its card: each is given a role only, never a state.

**`piece`** (`.nbt`)
- Vanilla structure files, compressed or plain, up to 8 MiB each.
- Patterns use them as `template("ns:name", ...)`.
- At most 256 pieces and blueprints combined are sent to players.

**`blueprint`** (`.nbt`)
- Vanilla structure files, placed whole and never stamped by patterns; size is checked against the `[blueprints]`
  limits at placement.
- A blueprint can ship a same-named `.star` file defining `on_built(b)`, as patterns do.
- **Capture blueprint** in the construction selection tools saves a selected area on the server as both a blueprint
  and a piece, up to 2 MiB. Captured blueprints are private to their creator until shared with a colony; data-pack
  blueprints are public and read-only.

**`resident_model`** (one folder per model)

```text
resident_model/<model>/
  main.json              Bedrock geometry
  main.animation.json    at least one animation
  textures/*.png         each texture becomes its own look
  folkways.json          optional
```

- `folkways.json` can set the clip names `idle_animation`, `walk_animation`, `work_animation` and
  `seated_animation`, `leisure_animations`, `weight` (how often the look is drawn, default 1) and a `fallback` skin.
  Without it, clip names follow Yes Steve Model: `idle`, `walk`, `swing_hand`, and `ride` or `sit`.
- The look id is `<ns>:model/<model>/<texture>`.
- Models render through GeckoLib. A client without GeckoLib shows the fallback
  skin instead.

**`resident_skin`** (`.png`, optional `.json`)
- Use the player skin layout: square and a multiple of 64 wide (64, 128, …).
- `<name>.json` beside the png may set `{"arms": "slim", "weight": 2}`. Without
  it, slim or wide arms are detected from the pixels.
- The look id is `<ns>:skin/<name>`.
- Models and skins share one budget: 8 MiB per file and 32 MiB in total.

## Data-pack registries

These are datapack registries. They load when the world loads; `/reload` does
not change them.

| Registry | Folder | What it is |
|---|---|---|
| `folkways_vanilla:resident_look` | `data/<ns>/folkways_vanilla/resident_look/` | One look, either a skin or a model |
| `folkways_vanilla:resident_look_set` | `data/<ns>/folkways_vanilla/resident_look_set/` | A named set a colony can pick on the **Look pool** page |
| `folkways_vanilla:resident_name` | `data/<ns>/folkways_vanilla/resident_name/` | First names and surnames, used on the **Name pool** page |

```json
{"type": "skin", "texture": "mypack:textures/entity/farmer.png", "arms": "slim", "weight": 2}
```

- A look's textures and models are client assets, so a resource pack has to
  ship them.
- A model look also needs `geometry`, `animations`, `texture` and a `fallback`
  skin.
- If a registry look has the same id as a look from the library folder, the
  registry look wins.

```json
{"looks": ["mypack:farmer", "local:skin/farmers/wren"]}
```

```json
{"names": ["Ada", "Bram"], "surnames": ["Holt", "Ward"]}
```

- Names are 1–16 characters each, and `surnames` is optional.
- New colonies draw from every name set merged.
- To replace the built-in names, override `folkways_vanilla:default`.

The `folkways:trait` registry loads traits for human residents from `data/<ns>/folkways/trait/*.json`; each
resident draws two compatible ones. For example:

```json
{"translation":"mypack.trait.careful","modifiers":[{"op":"multiply","stat":"folkways_core:work_speed","value":0.95}],"weights":{"comfort":1.2},"excludes":["folkways_vanilla:easygoing"]}
```

`modifiers` adjust resident stats or flags, optionally for a trade or activity; `weights` tune behaviour such as
chatting or seeking comfort; `excludes` and `compatibility` decide how traits pair.

Talk's `folkways_talk:persona` registry loads extra personas from `data/<ns>/folkways_talk/persona/*.json`. They
shape AI speech only. `match` selects residents by look ID, name or both, and the best match wins:

```json
{"match":{"look":"mypack:resident","name":"Qinghe"},"priority":100,"description":"Speaks gently and addresses others warmly."}
```

The `folkways:immigration` registry loads settler requirements from `data/<ns>/folkways/immigration/*.json`. Every
entry whose `population` the colony has reached applies, setting colony-wide minimums such as `average_mood`,
`average_bedroom_grade`, `average_bed_safety` or `average_bedroom_comfort`. Free beds and food are always required.
Vanilla ships `founding`, `hamlet`, `village` and `town`.

```json
{"population":10,"average_mood":55,"average_bed_safety":2}
```

## Other data files

**Several files of one name in a config folder.** The tuning files `folkways/street_crowd/config.json`,
`folkways/metric/config.json`, `folkways/metric/mood.json`, `folkways/facility_memory/{config,talk,tags}.json`,
`folkways/work_assignment/config.json`, `folkways/house_generator/config.json` and
`folkways/social/{relationships,topics,preferences,exclusive}.json` may each exist in several namespaces. Every
reload reads them in resource-id order (namespace first, then path) and layers them key by key: a later file wins
only where it names a key, a key it leaves out keeps what the files before it wrote, and a key no file names takes
the parser's own default. Objects are layered down to their leaves, so a later `ceilings` that names one metric
leaves the other metrics of an earlier file standing; an array and every other value are replaced whole. A file that
fails validation is reported in that loader's diagnostics list and dropped, and what the files before it wrote stays.
The mod's own file is one of those files: a data pack whose namespace sorts after `folkways_core` or
`folkways_vanilla` overrides the shipped values key by key, while one whose namespace sorts before them is overridden
by the shipped file wherever the shipped file names a key. No other data file is layered this way:
`folkways/feed/config.json`, for one, keeps whichever file is read last and replaces the others whole.

Facility definitions declare their cards in `ui.card`, such as
`{"build": [{"flag": "enabled"}], "control": [{"button": "open"}]}`: settings on the build side, manual operations
and readings on the control side. Either side may be omitted; optional `ui.places` offsets move the cards.

| File | What it does |
|---|---|
| `data/<recipe ns>/crafting_perks/<recipe path>.json` | Refund or byproduct for one recipe when a resident crafter has the matching perk, e.g. `{"refund": true, "byproduct": "minecraft:wheat_seeds", "count": 1}`. Recipes without a file get nothing. |
| `folkways_vanilla:gameplay/fishing_discoveries` (loot table) | Local discoveries found by the treasure-fishing perk. They are extra ordinary finds outside the fishery main output table, so style/effect modifiers and quality rolls do not touch them; the rare-fish perk raises the M21 high-tier chance rather than resampling `minecraft:gameplay/fishing`. |
| `folkways_core:colony_book` (recipe) | The colony book recipe. |

**Facility output**

A facility's main output table is a file at `data/<ns>/folkways/output/<name>.json`, loaded on world start and
`/reload`; files that fail validation are reported in the log and skipped, and skipped files and unreadable ids stay
in `OutputProfiles.diagnostics()`. A table lists main outputs only, never byproducts.

```json
{
  "schema_version": 1,
  "rolls": 2,
  "high_tier_chance": 0.25,
  "entries": [
    {"item": "minecraft:wheat", "weight": 3, "count": {"min": 2, "max": 4}},
    {"item": "minecraft:carrot", "count": 2},
    {"item": "minecraft:golden_apple", "weight": 1, "high_tier": true}
  ]
}
```

- `rolls` (1–64, default 1) is how many weighted draws one cycle makes.
- `high_tier_chance` (0–1, default 0) is the chance a draw picks a high-tier entry; when it picks high-tier but
  no high-tier entry is available it falls back to ordinary entries, and the other way round.
- Each entry needs `item`; `weight` (whole number, default 1) sets its share of a draw; `count` is a whole
  number or `{"min", "max"}` (default 1, 0–65536 per draw); `high_tier` marks a high-tier entry.
- `schema_version` (optional, default 1) must be 1. Unknown fields, unknown items and out-of-range values reject the file.
- The built-in fishery table `folkways_vanilla:fish` lists ordinary cod and salmon and the high-tier rare fish pufferfish and tropical fish; the fish building profile's work-scoped effects adjust its high-tier chance and count through M21. Treasure discoveries stay in `folkways_vanilla:gameplay/fishing_discoveries` and are not entries of this table.

**Facility processing**

A processing work at `data/<ns>/folkways/processing/<name>.json` (work id `<ns>:<name>`) defines one processing node for a facility. Files load on world start and `/reload`; files that fail validation are reported in the log and skipped, and skipped files and unreadable ids stay in `ProcessingProfiles.diagnostics()`. Processing works only through existing station, fuel and storage blocks inside the facility cells and the space above them: it registers no block, block entity, container or item, consumes inputs and fuel from those stores, waits `time_ticks`, then settles one main output stack through M21 and the quality rules into the stores. Recipes never produce byproducts.

```json
{
  "schema_version": 1,
  "facility": "folkways_vanilla:mine",
  "work": "folkways_vanilla:smelting",
  "name": "folkways.processing.work.mine_smelting",
  "station_tag": "folkways_vanilla:building/mine/smelt_station",
  "fuel_block_tag": "folkways_vanilla:building/mine/fuel",
  "stations_min": 1,
  "fuel_blocks_min": 1,
  "stores_min": 2,
  "premium_chance_add": 0.05,
  "classify_outputs": false,
  "recipes": [
    {
      "id": "smelt_iron",
      "inputs": [{"item": "minecraft:raw_iron", "count": 1}],
      "fuel": {"tag": "folkways_vanilla:building/mine/fuel_items", "count": 1},
      "time_ticks": 100,
      "output": {"item": "minecraft:iron_ingot", "count": 1},
      "premium_chance_add": 0.0,
      "skip_premium_inputs": false
    }
  ]
}
```

- `schema_version` defaults to 1 and only 1 is accepted. `facility`, `work` (activity id), `name` (card translation key), `station_tag`, `stores_min` and `recipes` are required. `stations_min` defaults to 1; `stores_min` must be at least 1. `fuel_block_tag` is a block tag for fuel blocks, with `fuel_blocks_min` defaulting to 1 when it is present and 0 otherwise. Blocks matching any processing work's station or fuel tags for the facility are never used as storage.
- `premium_chance_add` (0–1, default 0) adds to the facility's premium chance for this work. `classify_outputs` (`true`/`false`, default false) spreads outputs across output stores by item hash instead of always preferring the first store.
- Each recipe needs `id` (unique in the work; ids without a namespace take the work's namespace), 1–8 `inputs` and `time_ticks` (1–1200000). An input or fuel is `{"item" | "tag", "count"}` with count defaulting to 1. `output` is `{"item", "count"}` with count defaulting to 1.
- Omitting `output` keeps the input item and its components, changing only count and quality; such identity recipes need one input with count 1 and output count 1. `skip_premium_inputs` (default false) ignores already premium units when selecting inputs. A recipe's `premium_chance_add` is added to the work's value.
- Unknown fields, unknown items or tags, duplicate recipe ids and out-of-range values reject the whole file.

**Building profiles**

A building profile at `data/<ns>/folkways/building/<name>.json` (profile id `<ns>:<name>`) defines the four
evaluation layers for one facility (`facility` and optional `variant`). Profiles load on world start and `/reload`;
invalid files are logged and skipped, and `/reload` also reports static conflicts where two roots on the same axis can
both hold. Evaluation is derived from the world and is never saved.

```json
{
  "facility": "folkways_vanilla:farm",
  "variant": "crop",
  "schema_version": 1,
  "craft_slots": 2,
  "beauty_slots": 1,
  "styles": [
    {"id": "field", "name": "building.farm.field",
     "when": {"all": [{"metric": "canopy", "at_most": 0.49},
                      {"metric": "crop_cells", "at_least": 96, "min_sample": 16}]}}
  ],
  "modes": [],
  "nodes": [
    {"id": "contiguous", "style": "field", "parent": "field", "min_grade": 1,
     "when": {"metric": "contiguous_crop_cells", "at_least": 96},
     "effects": [{"stat": "folkways_core:primary_output_count", "add": 0.05}]}
  ],
  "craft": [],
  "beauty": []
}
```

- `styles` needs at least one root; `modes` is optional. Each axis evaluates independently: 0 matching roots means
  undetermined, exactly 1 is matched, more than 1 is a conflict (logged, no mainline effects). `craft_slots` defaults
  to 2 and `beauty_slots` to 1; matching entries fill the slots in declaration order and later matches are over limit.
  `scenery` on active beauty entries is summed into the derived scenery value.
- `sampling` (optional) tunes the hysteresis and probe reach used by facility scanners: `stable_samples` (1–64,
  default 2) is the number of consecutive samples a changed style or mode signature must hold before it replaces
  the confirmed one; `probe_reach` (0–64, default 4) and `cover_height` (0–256, default 12) set how far a scanner
  looks around and above a facility.
- `when` accepts `all`, `any` or `none` arrays (no script expressions) with a `scope` of `self` (default) or
  `linked`; a leaf compares one `metric` with `at_least`, `at_most`, `above`, `below` or `equals`, and can
  require `min_sample` readings. Missing metrics or too few samples leave the condition unresolved and are reported by
  diagnostics. A missing `when` on a node, craft or beauty entry always holds.
- Style nodes declare `style`, mode nodes declare `mode`; exactly one is required. `parent` defaults to the root and
  must stay on the same axis; `min_grade` (0–2) and an active parent are required before conditions are checked.
  `requires_mechanism` entries that are not available mark the entry `mechanism_not_ready` and contribute no effects.
- Effects list `stat` (a registered facility effect key) with one of `add` or `multiply` and an optional
  `scope`; omitted scope is facility-wide. Explicit scopes are `{"type":"parcel","role":...,"id":...}`,
  `{"type":"cell","predicate":...,"covered":...,"understory":...}`, `{"type":"entity","role":...,"id":...}` and
  `{"type":"work","id":...}`. Queries only return effects whose scope matches the supplied context, so a parcel,
  cell, entity or work effect never leaks into another context or the facility query.
- A style or mode root may also declare `effects` and an `attributes` object of named finite numbers. Root
  effects apply only while that root is matched, exactly like a node effect; attributes are structured values read by
  the owning facility (the mine reads `attributes.attendance` instead of matching style ids).
- The mine profile `folkways_vanilla:mine` evaluates two independent axes: style (wood vs mechanical) and mode
  (shaft vs open pit). Its thresholds, node conditions and attendance attributes all live in the profile. Its `parameters` may also set
  `mine.output.cycle_ticks` (2400), `mine.output.cooldown_ticks` (200), `mine.output.max_units` (64, clamped to
  1–65536), `mine.output.size_reference_cells` (64), `mine.output.size_factor_min` (0.5),
  `mine.output.size_factor_max` (2.0), `mine.resident.attendance_default` (1) and
  `mine.resident.attendance_radius` (8.0); each is optional and falls back to the value shown. Mine
  readings read blocks and items from `folkways_vanilla:building/mine/{wood_structure,ore,access,work_rock,smelt_station,fuel,lamp}`
  and the item tag `folkways_vanilla:building/mine/ore_items`.
- The fish profile `folkways_vanilla:fish` has two exclusive styles: `clear_fishing` (at most two spots, a shaded spot
  or a seat, no sorting/preserving mark) and `fishery_work` (three or more spots, or any sorting/preserving mark);
  anything else is undetermined. Its style nodes are `scenic` under clear fishing and `continuous_spots`, `sorting` and
  `preserving` under fishery work. Craft entries are `deep_water`, `flowing`, `night_fishing` and `lamp_shadow`; beauty
  entries are `water_pavilion` and `curved_bank`. Fishery readings count water surface cells, depth and deep area,
  water openness, living-water blocks, dry fishing spots that can cast onto water, shade, seats, rails, lamps, signs,
  decorations, storage containers and sorting/preserving stations; thresholds and the night tick window live in the
  profile parameters. Work-scoped effects reach only the fishing work through M16/M21 and beauty scenery is
  facility-wide; sorting and preserving require M14 from W30.
- Built-in effect keys are `folkways_core:primary_output_count` (fraction, facility cap +0.40),
  `folkways_core:high_tier_chance` (fraction, +0.10), `folkways_core:premium_chance` (fraction, +0.10) and
  `folkways_core:scenery` (points, add only, ceiling from config). Adds are summed, multipliers multiplied around 1
  and the total clamped between 0 and the key's ceiling; `scenery` only accepts `add`, and effect values must not
  be negative. Unknown keys reject the file; `FacilityEffectKeys.register` adds keys from other modules.
- Unknown fields, ids, references and out-of-range values reject the file. Limits: 8 styles, 8 modes, 128 nodes, 16
  craft, 16 beauty, condition depth 8, 64 conditions per `when`, 8 effects per entry.

**Feed profiles**

Feed diets and the grazing delivery table live at `data/<ns>/folkways/feed/<name>.json` and are reloaded on
world start and `/reload`; invalid files are reported in the log and skipped. Every file except the reserved
`config.json` is one diet profile: `animal` names the entity type, or `fallback: true` marks the single fallback
for species without a profile, `feeds` lists 1–16 item selectors (`minecraft:wheat` or `#namespace:tag`), and
`daily_demand` is feed per head per game day. `config.json` keeps the pen delivery table, and both of its table keys are **required**:
`delivery_coefficients` (1–32 tiers) lists `{min_grazing_cells_per_head, coefficient}` tiers in increasing threshold
order with non-increasing coefficients, and a pen's `grazing_cells / heads` ratio picks the lowest tier whose
threshold it reaches, so more grazing lowers the facility delivery share; every tier must write both of its keys.
`shortage_output_floor` (0–1) is the fraction of main output left when a pen is completely unfed. A `config.json`
that leaves either key out, or writes an unknown key, is rejected as a whole: it is reported in the log and in
`FeedProfiles.diagnostics()` (code `invalid_feed`) and the built-in table is used instead (tiers 0/1.0, 2/0.75,
4/0.55, 8/0.35, floor 0.25, forage 1.0/0.5). `forage` sets the grass model of the grazing parcels:
`capacity_per_cell` is the forage one cell whose block is in the `folkways_vanilla:grazeable` block tag holds,
and `regrowth_per_cell_per_day` is how much of it grows back each game day; the object may be omitted, and then
both default to 1.0 and 0.5, but once it is written both of its keys are required.

Pens settle one feed ledger per game day through the facility's own feed point and feed task:
`FacilityFeedTask` → `FacilityFeedPoint` → `FacilityFeedStore` draws the day's facility delivery requirement in
matching feed items from item storage blocks already standing inside the pasture zone (chests, barrels, vaults and
other usable item ports), records the grazing supply and the drawn delivery, and scales the main output count
between the floor and full when underfed. Grazing comes first: the `delivery_coefficients` share still sets the
grazing target `daily_demand × (1 − coefficient)`, but a pen only grazes what its forage stock holds, so the
facility requirement is `ceil(daily_demand − grazed)` — the same `ceil(daily_demand × coefficient)` while the
grass is full, and larger once grass runs short. At most once per zone per game day — never every tick or every
sweep — the grazing parcels are scanned for cells in `#folkways_vanilla:grazeable`; capacity is grazeable cells ×
`capacity_per_cell`, one day's regrowth (up to `regrowth_per_cell_per_day` per cell, capped at capacity) is added,
grazing takes its supply, and the stock never goes below zero. Same-day refreshes reuse the settled reading, newly
grazeable cells start full and lost cells are clipped from capacity, and the forage stock is saved with the colony
and read back on reload. Missing feed from both sources never kills animals, never consumes other stored goods and
never produces negative stock. No new block, block entity, container or item is added; the pen card's feed button
moves held feed into the pen's existing storage blocks.

The pen card reports feed demand, intake, grazing, forage stock/capacity with the grazeable cell count, the daily
grazing need, grazeable days (stock divided by the grazing need, or that grazing is not needed), delivered/required,
stored feed (with its premium part), how many days the storage covers the daily delivery requirement (or that grazing
covers it), the source split between facility storage and grazing, the quality the pen actually used (ordinary or
premium), whether the premium feed guarantee is active and whether it is fed.

A stack counts as premium feed only when it is in `folkways_vanilla:premium_feed` and carries a registered quality
whose feed guarantee applies to animal products; premium feed stays an ordinary feed stack with a quality component,
with no separate item. A pen's ledger records premium only when it drew a positive delivery and every drawn unit
was premium; mixing ordinary feed or drawing nothing records ordinary. The quality is saved with the ledger and read
back on reload.

When the ledger records premium feed for the day, the pen's `QualityFeedRule` guarantee is active: every unit of
that pen's animal main output comes out premium, bypassing the facility premium chance and the usual item
eligibility tag, so wool and other animal products are covered as well. Mixing ordinary feed, drawing nothing or
running out ends the guarantee; ordinary feed never activates it. The guarantee only changes the quality of that
pen's main output — counts and drops stay the same and every pen is independent — and it is derived from the
persisted ledger quality, so it survives reload.

Automated insertion into a pasture's feed storage (hoppers, item pipes and other item-handler capabilities) is
guarded per facility: only items tagged `folkways_vanilla:animal_feed` are admitted, so human food is filtered out.
Direct player container access is not restricted.

```json
{
  "schema_version": 1,
  "animal": "minecraft:cow",
  "feeds": ["#folkways_vanilla:animal_feed/forage", "#folkways_vanilla:animal_feed/grain"],
  "daily_demand": 4.0
}
```

`config.json`:

```json
{
  "schema_version": 1,
  "delivery_coefficients": [
    {"min_grazing_cells_per_head": 0.0, "coefficient": 1.0},
    {"min_grazing_cells_per_head": 2.0, "coefficient": 0.75},
    {"min_grazing_cells_per_head": 4.0, "coefficient": 0.55},
    {"min_grazing_cells_per_head": 8.0, "coefficient": 0.35}
  ],
  "shortage_output_floor": 0.25,
  "forage": {"capacity_per_cell": 1.0, "regrowth_per_cell_per_day": 0.5}
}
```

**Pasture nursery**

The calf tuning of a pasture is one fixed file, `data/folkways_vanilla/folkways/pasture/config.json`, read on world
start and `/reload`. No other namespace is read for it: a data pack changes it only by shipping the same resource
id. `schema_version` (1) is optional; `calf` is required and must write both `growth_multiplier` (a finite number
greater than 1.0; the default is 1.5) and `auto_move_adults` (a boolean; the default is true). Unknown keys are
rejected. A file that fails validation only logs a warning and the defaults are used; unlike the other tuning files
it keeps no diagnostics list, so `/folkways debug diagnostics` does not show it.

```json
{
  "schema_version": 1,
  "calf": {"growth_multiplier": 1.5, "auto_move_adults": true}
}
```

Machine rules for the machine and automation interface live at `data/<ns>/folkways/machine/<name>.json` and reload
with data packs; invalid files are logged and skipped. Each file configures one machine provider named by `provider`:
`enabled` turns that provider's indicators, works and status on or off, `automation` marks whether its machines run
unattended, `work_area_reach` (0–16, default 1) is how many cells ahead an actuator's work area reaches, and
`weights` scales its four mechanical indicators `power`, `transmission`, `actuators` and `work_area` (default 1.0
each). Reading machine works, status or indicators never produces items, changes blocks or changes work speed. The
vanilla provider `folkways_vanilla:vanilla` reads blocks tagged `folkways_vanilla:building/mechanical` (with
`power`, `transmission` and `actuators` sub-tags) at reduced weight and declares no parcel work; the optional
Create provider `folkways_core:create` reads kinetic parts at full weight and declares mining, felling, harvesting
and tilling for its drill, saw, harvester and plough on matching parcel roles.

```json
{
  "schema_version": 1,
  "provider": "folkways_vanilla:vanilla",
  "enabled": true,
  "automation": false,
  "work_area_reach": 1,
  "weights": {"power": 0.5, "transmission": 0.5, "actuators": 0.5, "work_area": 0.25}
}
```

The life preset is the one place a player picks how busy the colony feels: quiet, life or bustling, on the game
settings page, stored as `[living] lifePreset` in `folkways_core-server.toml` and defaulting to life. A preset is not a
second system and holds no numbers of its own; it only says which value a group of already existing fields takes when
no data pack names that field itself, so every single field stays overridable as before. The fields it decides are the
street crowd layer's `base_density` and `scenery_weight`, the shared metric `local_radius` and the `scenery` and
`leisure` mood sources of `folkways/metric/mood.json`:

| Preset | `base_density` | `scenery_weight` | `local_radius` | `scenery` mood | `leisure` mood |
|---|---|---|---|---|---|
| `quiet` | 0 | 0 | 0 | off | off |
| `life` (default) | 0.4 | 100 | 16 | on, strength 5.0 over index 0.0–0.1 | on, strength 3.0 over index 0.0–0.1 |
| `bustling` | 1.0 | 100 | 16 | as life | as life |

No preset ever switches relationship friction, the Exclusive hook, resident topics or preferences on, and none depends
on Talk: those keep whatever their own data files say. Changing the preset re-reads the files the last data pack reload
kept, so nothing is left behind and going back to quiet restores the quiet values exactly. Bustling makes every road
segment carry walkers whatever scenery stands beside it, up to the layer's own segment and walker budget (256 / 128),
so it costs more to draw; picking life again drops straight back. The first time the game settings page opens it says
which preset is in force and that it can be changed.

Facility metric tuning for the unified read layer lives at `data/<ns>/folkways/metric/config.json` and reloads with
data packs; invalid files are logged, reported in `FacilityMetricSettings.diagnostics()` (code
`invalid_metric_config`) and skipped. The engine produces two independent metrics, `LEISURE` and `SCENERY`, with one
shared derivation and one shared config; shared fields are `local_radius` (16 at the life and bustling tiers: one road segment, so a facility beside a road reaches that segment's sample points; 0 at the quiet tier, where only a source at the same anchor counts; when no data pack names it the life preset decides), `local_top_n` (integer, default 1), `distance_exponent` (default 1), `repeat_decay` (0–1, default 0: only the
strongest source of one family counts), `diversity_weight` (default 0) and `display_scale` (default 100: a 0–1 value
is shown as value × 100). Optional `ceilings` maps a metric id to its positive ceiling: `leisure` defaults to 100
and `scenery` keeps following the configured W11 facility scenery cap unless explicitly set. Readings are derived on
demand for each metric from the explicit sources facilities publish (`folkways_core:scenery` for production
facilities; leisure facility evidence and traits per metric), cached per metric until its sources or the config change, and never
saved to the world. The same source id may exist independently in both metric tables and never overwrites the other
metric.

```json
{
  "schema_version": 1,
  "local_top_n": 1,
  "distance_exponent": 1.0,
  "repeat_decay": 0.0,
  "diversity_weight": 0.0,
  "display_scale": 100.0,
  "ceilings": {
    "leisure": 100.0
  }
}
```

Street crowd tuning lives at `data/<ns>/folkways/street_crowd/config.json` and reloads with data packs; invalid files
are logged, reported in `StreetCrowdSettings.diagnostics()` and skipped. The plan reads only the existing W37 route
geometry, built roads' own marks and street districts' atlas streets, and reads only the unified
`FacilityMetricField` `SCENERY` metric for scenery; it never edits resident way graphs, jobs, production or scenery. Every field is optional; a field no data pack names follows the life preset, and every other field keeps its own
default: `base_density` (0.4 at the life tier, below the 0.5 a 16 block segment needs for one walker, so a bare
street stays quiet; 1.0 at the bustling tier; 0 at the quiet tier), `min_density` 0, `max_density` 1,
`scenery_weight` (100 at the life and bustling tiers: it turns the local scenery reading of a segment into the
walkers it carries; 0 at the quiet tier), `footfall_weight` 0, `width_bonus` 0, `tier_bonus` `{}`, `environment_enabled` false with
`day_ratio`/`night_ratio`/`rain_ratio`/`snow_ratio` 1, `scenery_samples` 1, `footfall_enabled` true with
`footfall_radius` 0 and `footfall_cap` 1, `segment_length` 16 (8–16), `reduced_ratio` 0.5, `max_segments` 256,
`max_walkers` 128 and `render_distance` 64. The quiet life preset sets `base_density` and `scenery_weight` back to
0, where no tuning produces a walker at all. Per segment the density is
`clamp(base_density × widthFactor × (1 + scenery_weight × S + footfall_weight × F), min, max) × E × P` where `P` is
1 for NORMAL, `reduced_ratio` for REDUCED and 0 for NONE, and `target = round(density × segment_length_of_segment / 16)`.
Every derived road or street district gets a card whose `street_crowd` choice stores NORMAL, REDUCED or NONE in the
colony's sparse policy bag; a road built before route geometry existed stays listed with an unresolved reason and draws
no walkers.

```json
{
  "schema_version": 1,
  "min_density": 0.0,
  "max_density": 1.0,
  "footfall_weight": 0.0,
  "segment_length": 16,
  "reduced_ratio": 0.5,
  "scenery_samples": 1,
  "footfall_enabled": true,
  "footfall_radius": 0.0,
  "footfall_cap": 1.0,
  "width_bonus": 0.0,
  "tier_bonus": {},
  "environment_enabled": false,
  "day_ratio": 1.0,
  "night_ratio": 1.0,
  "rain_ratio": 1.0,
  "snow_ratio": 1.0,
  "max_segments": 256,
  "max_walkers": 128,
  "render_distance": 64.0
}
```

Resident facility work-state tuning lives at `data/<ns>/folkways/work_assignment/config.json` and reloads with
data packs; invalid files are logged, reported in `WorkAssignmentSettings.diagnostics()` and skipped. Every field
is optional: `priority_tier_steps` (integer, default 1) is how many keenness tiers a resident's Priority state
lowers in candidate ordering, and `dedicated_resident_limit` (integer, default 1, 0 disables dedication) is how
many residents one facility may be dedicated to. Neither changes work speed, output, licences or personal needs;
Ignore and Exclusive filter candidates directly, and facility whitelist, blacklist and dedication only narrow
candidates further. Existing saved policies are kept when this setting changes.

```json
{
  "schema_version": 1,
  "priority_tier_steps": 1,
  "dedicated_resident_limit": 1
}
```

Metric mood source tuning lives at `data/<ns>/folkways/metric/mood.json` and reloads with data packs; invalid files
are logged, reported in `FacilityMetricMoodSettings.diagnostics()` (code `invalid_metric_mood_config`) and skipped.
Top-level `leisure` and `scenery` objects independently configure the two metric mood reasons with the same fields;
every field is optional: `scope` (only `region`: the regional/colony metric index, never a local value), `enabled`,
`strength` (the maximum mood points, non-negative) and `index_min` / `index_max` (the index interval linearly mapped
onto 0..strength and clamped to that interval). A field no data pack names follows the life preset: at the life and
bustling tiers the scenery source is on at a low strength (`enabled` true, `strength` 5.0, `index_min` 0.0,
`index_max` 0.1), so a change in the regional scenery index changes resident mood, and the leisure source is on
milder (`enabled` true, `strength` 3.0, `index_min` 0.0, `index_max` 0.1); at the quiet tier both are off
(`enabled` false, `strength` 0.0, `index_min` 0.0, `index_max` 1.0). The bundled file names none of these fields, so
the preset in force decides. Setting a metric's `enabled` to false or its `strength` to 0 turns that reason off
completely. The source reads only the cached regional index at the existing mood
refresh cadence, adds no scanner, contributes only non-negative (mild positive, no default penalty) points, and
returns zero without touching mood when disabled or without data. The two reasons stay separate — `scenery` and
`leisure_venue` — and are never merged into one value; `leisure_venue` never collides with the resident personal
`leisure` reason. The read-only `SceneryQualitySignal` in the core scenery API reads only the `SCENERY` metric and
is reserved for a future resident quality system: it is never saved and takes part in no settlement.
`LeisureFamilies` loads only the `folkways/leisure/` folder; the mood config lives apart at `folkways/metric/mood.json` and is never parsed as a leisure family.

The bundled file names no tier field at all, so the life preset decides:

```json
{
  "schema_version": 1
}
```

A data pack that names a field keeps it whatever the preset is; naming the whole pair pins the quiet values:

```json
{
  "schema_version": 1,
  "leisure": {
    "enabled": false,
    "scope": "region",
    "strength": 0.0,
    "index_min": 0.0,
    "index_max": 1.0
  },
  "scenery": {
    "enabled": true,
    "scope": "region",
    "strength": 5.0,
    "index_min": 0.0,
    "index_max": 0.1
  }
}
```

Resident relationship tuning (M24) lives at `data/<ns>/folkways/social/relationships.json` and reloads with data
packs; invalid files are logged, reported in `SocialSettings.diagnostics()` (code `invalid_social_settings_config`)
and skipped. Every field is optional and omitted fields keep the pre-W39 behavior: `worked_together_counts_as_affinity`
(default true, shared work still counts toward affinity), `familiarity_enabled` (default false) and
`friction_enabled` (default false), with the existing friend/rival/mentor thresholds 20/20/60 and factors
1.03/0.97/1.15 unchanged. The bundled file selects the conservative tier: shared work feeds familiarity only
(`familiarity_threshold` 12 for three effective shared jobs, `familiarity_work_speed` 1.02), friction stays off
by default (`friction_threshold` 8, `friction_window_ticks` 24000, `friction_work_speed` 0.98), and friend, rival
and mentor keep their factors; `companion_threshold` defaults to 60. All relationship axes are derived on demand from
the existing `Mood.Memory` entries with no new relation table, no new persisted field and no load or per-tick full
scan; at most one positive and one negative work modifier apply without stacking, and only for the work both residents
are doing right now.

Facility preference tuning (M25) lives at `data/<ns>/folkways/social/preferences.json` and reloads with data
packs; invalid files are logged, reported in `ResidentPreferenceSettings.diagnostics()` (code
`invalid_preference_settings_config`) and skipped. Every field is optional and omitted fields keep the most
conservative tier (nothing drawn, no mood change, no panel section). `enabled` is the master switch;
`initial_likes` and `initial_dislikes` (0 or 1) set how many permanent preferences are drawn deterministically
from the resident UUID out of the registered production facility kinds (`FacilityCatalog` production entries);
`dislike_enabled` independently switches off every dislike effect and draw; `like_mood` (non-negative) and
`dislike_mood` (non-positive) are the mood source strengths while working a matching facility kind;
`temporary_enabled`, `temporary_days`, `temporary_chance`, `temporary_duration_days`,
`temporary_like_weight` and `temporary_dislike_weight` control the low-probability temporary preference checked
only at a day boundary after working the same facility kind for the configured number of days; `panel_enabled`
adds the preference summary and entries to the resident reading. Preferences only feed a `preference` mood
source (never a direct work-speed or output modifier; mood itself keeps its existing indirect effect) and are
derived on demand or updated at day boundaries, never recomputed in full on load or every tick. Temporary
preferences are stored as an optional per-resident field; saves without it load as having none. The bundled file
keeps every switch off and every value zero.

Exclusive social hook tuning (M26) lives at `data/<ns>/folkways/social/exclusive.json` and reloads with data packs;
invalid files are logged, reported in `ExclusiveHookSettings.diagnostics()` (code
`invalid_exclusive_settings_config`) and skipped. It only consumes the read-only `ExclusiveBinding` provided by
resident-side Exclusive assignments (M32/W57); it never reads facility-side whitelist, blacklist or dedicated-resident
admission and never changes work assignment. Without a binding or with the switches off it stays dormant and changes
no resident. Every field is optional and omitted fields keep the most conservative tier (no extra effect):
`focus_enabled` (default false) and `focus_work_speed` (default 1.0, above 1.0 when enabled) add an optional
work-speed focus modifier only while the resident is doing the bound facility's work, taking the maximum with the
friend/partner positive modifier instead of stacking; `isolation_enabled` (default false),
`isolation_threshold_ticks` (default 0, positive when enabled) and `isolation_mood` (default 0, negative when
enabled) add an optional independent `isolation` mood source only while working at the bound facility and more than
the threshold since the last chat memory. No new persisted field or work scheduling is added. The bundled file keeps
every switch off and every value neutral.

Resident topic and speech tuning (M29) lives at `data/<ns>/folkways/social/topics.json` and reloads with data packs;
invalid files are logged, reported in `SocialTopicSettings.diagnostics()` (code
`invalid_social_topic_settings_config`) and skipped. Every threshold, probability, weight and switch is data-driven
and omitted fields keep the most conservative tier: `enabled` (default false), `chance` (0), `fact_ttl_ticks` (0),
`max_facts_per_source` (0), `repeat_cooldown_ticks` (0), `replies_enabled` (false), `reply_chance` (0),
`language` (`*`), `topic_weights`, `tone_weights`, `preference_weight` (0) and `familiarity_weight` (0), plus
optional `schema_version` (1). Facts are derived on demand only when an existing conversation event starts, from the
in-memory `ColonyTopics` log, the two speakers' active work and the speaking resident's current mood reasons; there
is no load-time or per-tick full rescan, no heard/source/propagation table and no saved field. The model reads
`(topic, voice, tone, language)` preset pools; voices (participant, non-participant, commentary) never mix, empty
pools skip speaking instead of generating text, and the last line per speaker and pool is avoided in memory only.
`preference_weight` and `familiarity_weight` optionally read W40 preference and W39 familiarity as soft readiness
weights without changing either system. The built-in text source reuses the existing talk templates in the optional
talk host; the W45 facility text library registers the facility-status pools described below, while work-form
stays silent.
The bundled file keeps every switch off and every value at the conservative default.

Facility recent memory tuning (M27) lives at `data/<ns>/folkways/facility_memory/config.json` and reloads with
data packs; invalid files are logged, reported in `FacilityMemorySettings.diagnostics()` (code
`invalid_facility_memory_config`) and skipped. Every mode, bound, TTL, weight and merge window is data-driven, and
omitted fields keep the shipped, most conservative tier: `schema_version` (1), `mode` (`off`, `panel`,
`panel_and_talk` or `gentle_link`; default `panel_and_talk`), `max_events` (8-16, default 12),
`idle_after_ticks` (default 24000), `gentle_link_hints` (default false), `tracked_facility_kinds` (the five
production facility kinds `folkways_vanilla:farm`, `pasture`, `mine`, `fish` and `forestry`) and per-category
`enabled`, `ttl_days` (2-5), `weight` (>= 0) and `merge_window_ticks` (>= 0) for `busy`, `idle`,
`incident`, `output`, `staff` and `custom`. Without the optional talk host, `panel_and_talk` and
`gentle_link` degrade to `panel` while the panel stays visible, and the configured and effective modes are always
reported together. Each colony keeps a bounded per-facility event ring in its kept bag under
`folkways_core:facility_memory`, keyed by facility UUID: same facility, kind and source events merge inside the
short window, categories expire by TTL, the ring trims at `max_events`, entries written in an older or unversioned
format read as empty, and removing a facility clears its entry so a new UUID inherits nothing. Events carry only
typed fields (kind, tone, source, time, severity, count, participants and an optional typed detail id), never free
text, and are reported through `FacilityMemorySink` / `FacilityMemorySource` or on-demand work activity, never by
a load-time or per-tick full rescan. Busy and idle derive from real work activity with low weight; incident has no
source and generates nothing; output stays unwired from M21 and reports that it requires an output baseline; staff
reports that it has no reliable source; `FacilityMemoryStatus` explains every kind's source and reason. Only the
five tracked production facilities add one recent-status line to their card, chosen on demand from the shipped
neutral card preset pool by the facility's single W45 activeTag (see below); a facility with no activeTag, an
untracked kind and leisure facilities stay blank without inventing a state. The optional kept-bag entry is the
only added persisted data: the save format rises to version 28 with an empty migration step and saves without the
entry read as an empty memory.

Facility recent-status talk tuning (M28) lives at `data/<ns>/folkways/facility_memory/talk.json` and reloads with
data packs; invalid files are logged, reported in `FacilityMemoryTalkSettings.diagnostics()` (code
`invalid_facility_memory_talk_config`) and skipped. Every field is data-driven, and omitted fields keep the shipped,
most conservative tier: optional `schema_version` (1), `enabled` (default false), `chance` (default 0; when enabled
must be greater than 0 and at most 1), `cooldown_ticks` (default 0; when enabled must be greater than 0) and
`weight` (default 1.0, finite and >= 0). The projection is read-only and derived on demand only when an existing
conversation event occurs, never on load or every tick: `FacilityMemoryTopic` exposes the bounded stored events of
the five tracked production facilities, and `FacilityMemoryBridge` hands them to the W42 fact/voice/pool/bridge path
without adding a speech system, network packet or protocol field. Each conversation mentions at most one facility
status; the same facility respects its in-memory cooldown, and a recent `ColonyTopics` event for the same facility
dedupes the mention. No proximity to the facility is required. Where a pooled line exists, participants speak in the
first-person voice and uninvolved residents in the hearsay voice chosen by W42; pools never mix, and with no pooled
line the default-template facility branch stays silent instead of generating or falling back. No real recent status
means no mention and no fabrication from hearsay; no heard state, propagation chain or resident knowledge table is
stored, and no persistence fields are added. The optional AI prompt receives only the structured fact (facility
name, activeTag state, relative time and source category) under the existing talk AI settings, and nothing is sent
while AI is off. W42 topic weights and the W39/W40 read-only familiarity and preference hints may softly scale the
willingness to chat without changing either system. Without the optional talk host nothing bubbles and the path
degrades normally.

Facility activeTag mapping and preset text library (W45) live at `data/<ns>/folkways/facility_memory/tags.json` and
reload with data packs; invalid files are logged, reported in `FacilityTagSettings.diagnostics()` (code
`invalid_facility_tag_config`) and skipped while the previous valid tier falls back to the shipped defaults. The
file is data only: optional `schema_version` (1), `kind_states` mapping a memory kind id (`busy`, `idle`, `incident`,
`staff`, `custom`) to one shipped state and `detail_states` mapping a typed detail or work-doing id to one shipped
state; omitted fields keep the shipped mapping. The shipped mapping takes the state from the event detail first and
its kind second, and maps real work doings `folkways_vanilla:planting` to `planting`, `harvesting` to `harvest`,
`replanting` to `replanting`, `logging` to `logging`, and the three real detail sources below to their matching
states. Every tracked facility holds at most one activeTag at a time: a fresh specific event or real current work
activity beats the busy/idle fallback, a working facility falls back to busy, and a facility with no tag stays blank
and is not spoken about. Active tag resolution is read-only and on demand; it never writes, adds no persisted field
and keeps DataVersion 28. Real report sources are a pasture's daily feed ledger (`folkways_vanilla:pasture_feed`,
detail `feed_low` when the settled day is not fully fed), a mine cycle's real high-tier output
(`folkways_vanilla:mine_output`, detail `rich_vein`) and a facility fishing catch with a high-tier unit
(`folkways_vanilla:fish_catch`, detail `good_catch`, carrying the catcher as participant); farm planting/harvest
and forestry replanting/logging come from the current residents' real work doings. `slow_catch`, `calf_boom`,
`just_repaired`, `staff_change` and `incident` keep their shipped text and mapping but have no real source in this
workflow and never trigger; `incident` and `staff_change` trigger only if a future registered source reports their
memory kind or detail. The shipped text library registers the preset text library v0.4 into the existing W42/W44
pool path: five production facilities x six states x three views (neutral card, first-person participant, hearsay
non-participant) x three lines = 270 lines under
`folkways.facility_text.<facility>.<state>.<card|participant|heard>.<1..3>`, plus six generic listener replies under
`folkways.facility_text.reply.<1..6>`, in all four catalogs (en_us, zh_cn, zh_hk, zh_tw). Card lines use a neutral
CARD view and are cached in memory per facility until the activeTag or a config revision changes, avoiding the
immediately previous line of the same tag pool; missing pools render blank instead of generating text. Talk pools
never mix views, and a listener's reply is a transient six-entry random choice with bounded in-memory anti-repeat
that creates no heard state, no colony topic and no facility memory write. No blocks, block entities, containers,
items or entities are registered, M21 stays unwired, and work assignment, resident actions, output, premium chance,
work speed, grades, styles, relationships and mood are unchanged; leisure facilities keep no W45 text.

Leisure facility families live at `data/<ns>/folkways/leisure/<name>.json` (family id `<ns>:<name>`) and reload with
data packs; the shared facility metric tuning lives at `data/<ns>/folkways/metric/config.json`
(`FacilityMetricSettings.diagnostics()`; its `ceilings.leisure` defaults to 100). Every leisure facility family —
zoo, aquarium, restaurant, public tavern, tea house, theatre, bathhouse and fairground — uses this one model and
this one folder; there is no separate scenery venue folder or family type. Invalid family files are logged,
reported in `LeisureFamilies.diagnostics()` (code `invalid_leisure_family`) and skipped. A family declares
`schema_version` (1), `family` (must match the file id), `implemented` (default false), `name` (translation key),
optional `tags`, `scan_margin` (integer, default 0) and `evidence` rules with `id`, `name`, `kind` (`block` or
`entity`), `match` (block or entity ids), `at_least`, `weight` and `required` (default false), plus optional
`traits`. There is no `scenery_source` switch: unknown root keys are rejected, and scenery comes only from the
family's `scenery` trait effects. Optional `traits` is an array of additive trait lines: each line has `id`, `name`
(translation key), `stack` (default false: only the highest unlocked tier of the line contributes; true adds every
unlocked tier) and `levels`; each level has `tier` (integer >= 1), `name`, a `condition` and an optional `effects`
object of finite numbers (`leisure` adds to LEISURE and `scenery` adds to SCENERY). Conditions are data-only trees:
a threshold is `{"metric", "name", "at_least"}` and composites are `{"all": [...]}` or `{"any": [...]}`. Every
threshold lives in the file; conditions read the evidence counts already gathered for the family. All lines
evaluate independently and unlock together (no exclusive slot, primary style, grade or upgrade track), and only
active levels (highest unlocked tier per line, or every unlocked tier when `stack` is true; different lines always
add) contribute effects. Every level, locked or unlocked, keeps its condition, current value, target and missing
requirements for the card hover data and the unified facility detail shell. Evidence is counted on demand when a
leisure card or detail is read and cached by the existing block watch. A recognized facility publishes its
satisfied evidence score and `leisure` trait effects to LEISURE under its own family and source id, never merged
with a production facility source; its own scenery value (the active `scenery` trait effects, zero without an active
scenery trait) goes through the one facility scenery source publish/remove path every production facility uses,
scaled only by road access, and a non-positive value registers no SCENERY source. The two metrics never sum into
each other, and one facility may show both a leisure value and a scenery value. The
`unreachable` card line is a generic rule: it appears only when the facility contributes to SCENERY but has no
road access. An implemented family needs at least one required rule; a reserved family has no evidence rules and
is never recognized or evaluated. The shipped folder holds twelve families. Eight are implemented and registered
in the Operations facility catalog as leisure facilities (all in the `folkways_vanilla:leisure` colony
enrollment), staying distinct from Kaleidoscope Tavern/Cookery and residential leisure rooms:
`folkways_vanilla:zoo` and `folkways_vanilla:aquarium` (carrying scenery trait effects), and
`folkways_vanilla:restaurant`, `folkways_vanilla:public_tavern`, `folkways_vanilla:tea_house` (tea house / cafe),
`folkways_vanilla:theatre` (theatre / music stage), `folkways_vanilla:bathhouse` (bathhouse / hot spring) and
`folkways_vanilla:fairground` (fairground / amusement fair), which carry conservatively `stack` false trait lines
whose every level declares `leisure` +1 and `scenery` +1. `folkways_vanilla:botanical_garden`, `folkways_vanilla:museum`,
`folkways_vanilla:observation_tower` and `folkways_vanilla:plaza` are reserved data-only families with data-only
traits. Every threshold, weight and condition lives in the data files with the conservative default (no evidence
means unrecognized, zero score and no unlocked trait); readings are derived on demand and cached, never saved. A
leisure facility exposes only the read-only `FacilityMetricField` LEISURE and SCENERY metrics for future M23/W38
road traffic: no road-flow integration, no placeholder data, no new block/block entity/container/item/entity and no
new saved field. The read-only future service/dining interface is reserved as `LeisureService` / `LeisureServices`
in the core leisure API: it ships no provider, loads no data file, runs nothing at startup or on a tick, implements
no consumption, stock, ordering, menu price, currency, staff or customer, and its registry stays empty by default.
The core API is `LeisureFamily`, `LeisureFamilies`, `LeisureEvaluation`, `LeisureSources` and `VenueEvidenceRule`,
all in `core.leisure.api`.

## Debug commands

`/folkways debug` (permission level 2) answers read-only questions from the same registries gameplay and cards use,
without changing the world:

- `diagnostics` lists the skipped or unreadable building, output, processing, feed, machine, scenery, street crowd
  and facility memory configs from the last reload, and says so when there are none.
- `settings` prints the four facility effect ceilings (output count, high-tier chance, premium chance, scenery), whether
  each comes from the default or a `folkways_core-server.toml` override, the grade-to-level map with its output
  bonuses, and the facility memory mode with its effective mode.
- `profiles` lists the loaded ids and counts for building, output, processing, feed and machine profiles.
- `building <id>`, `output <id>` and `feed <animal>` print one loaded profile: parameters, styles, nodes, entries or
  the diet and pen delivery config.
- `scenery` prints the local and regional scenery readings at the player's block (0–1 value and 0–100 display value),
  the active scenery settings and the contributing sources.
- `streetcrowd` prints the current colony's derived street crowd plan in the player's dimension: the active settings,
  each street's owner, source, policy, width, length and segment count, any unresolved reason, and up to 64 segment
  density/target lines, plus whether `max_segments` truncated the plan.
- `facilitymemory` prints the current colony's facility memory: configured and effective modes, talk availability,
  the bound and idle threshold, every category's switch, TTL, weight, merge window, source availability and reason,
  and each tracked facility's summaries and stored events.
- `here` lists the colony facilities covering the player's block, with their parameters and card lines.

## Tags

None of the shipped tags use `"replace": true`, so a data pack can add entries.
Item filters in patterns and colony settings also accept any `#tag`.

**Storage and networks**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_core:store/allowed` | block | Lets a plain `Container` block enroll as a store |
| `folkways_core:store/refused` | block | Never used as a store; overrides every integration and `store/allowed` |
| `folkways_core:store/candidates` | block | Client hint for blocks that can be enrolled |
| `folkways_core:network_access/take`, `/put`, `/craft` | block | The most an AE2, RS2 or QIO device may do; its facility card under **Facilities** narrows it ([INTEGRATIONS.md](INTEGRATIONS.md)) |

**Residents and movement**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_core:no_footing` | block | Residents never stand on top of or climb these |
| `folkways_vanilla:kitchen/appliance_tops` | block | Appliances whose tops residents do not stand on |
| `folkways_core:climbable` | block | Residents climb these like ladders |
| `folkways_core:fast_walk` | block | Residents walk faster on these and prefer them; ships common paving |

**Food and mood**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_vanilla:resident_food` | item | Default for the colony's food setting; built from `resident_food_vanilla`, `_cookery` and `_farmers_delight` |
| `folkways_vanilla:unsafe_food` | item | Never eaten |
| `folkways_vanilla:fine_meals` | item | Eating one lifts mood |
| `folkways_vanilla:food_groups/{meat,fish,stew,grain,vegetable,fruit}` | item | Meal variety for mood; untagged food counts as "other" |
| `folkways_vanilla:animal_feed` | item | All animal feed; built from the four subtags below |
| `folkways_vanilla:animal_feed/{forage,grain,vegetable,treat}` | item | Feed groups diet profiles accept and species check against |
| `folkways_vanilla:grazeable` | block | Blocks inside a grazing parcel that hold forage; nothing is hard-coded in Java |

**Quality**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_vanilla:premium_eligible` | item | Items that may carry a quality; built from the three tags below |
| `folkways_vanilla:premium_ingredient` | item | Ingredients checked when a recipe passes quality to its output |
| `folkways_vanilla:premium_food` | item | Vanilla foods that can carry a quality; the eating bonus follows the component on any edible stack |
| `folkways_vanilla:premium_feed` | item | Feed a pen accepts that may carry a quality |

A stack's quality is the `folkways_core:quality` data component; without it the stack is ordinary. Any edible stack
that carries a quality gains that quality's direct-eating bonus: hunger and saturation are scaled and rounded as the
quality defines, then capped by the player's food bar, and the tooltip shows the same final values. Facility output
rolls each unit separately for premium before delivery: the chance is the facility level baseline plus capped
facility modifiers, only items in `folkways_vanilla:premium_eligible` can come out premium (a pen with an active
premium-feed guarantee is the exception: its animal main output is premium regardless), and the units are split
into ordinary and premium stacks without changing the total.

**Spaces and dining**

Spaces are defined in data-pack `folkways/space/*.json` files. `region` is `enclosed` (found from an `anchor` block
tag, with functional block tags in `needs`), `facility` (a drawn facility kind, by `delegation`) or `excavation`;
`serves` names the trades, activities or uses it helps; `criteria` lists named world scorers, optionally with
parameters such as `{"scorer":"light","minimum":8}`. Vanilla ships bedroom, dining, kitchen, leisure, workshop,
smithy, farm, pasture, forestry, mine and fishery spaces.

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_core:housing/{storage,table,lighting}` | block | Functional furnishings required by room uses |
| `folkways_core:field/<field>/<strength>` | block | Local `comfort` and `safety` sources |
| `folkways_core:field/noisy_workstations` | block | Completed work at these blocks produces temporary noise |
| `folkways_vanilla:dining/tables` | block | Dining tables. Empty by default. Fences and slabs do not count unless explicitly tagged or supported by an integration. |
| `folkways_vanilla:dining/chairs` | block | Seats; bottom-half stairs always count |

**Farming, foraging and clearing**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_vanilla:weeds` | block | Cleared when a field clears grass |
| `folkways_vanilla:compostable_seeds` | item | Only tagged sowable items (seeds and saplings by default) can be composted |
| `folkways_vanilla:flowers` | block | Cleared when a field clears flowers |
| `folkways_vanilla:tillable_under_weeds` | block | Ground that can be tilled once weeds are gone |
| `folkways_vanilla:soil_to_prepare` | block | Natural soils residents prepare as farmland even when a vanilla hoe cannot till them |
| `folkways_vanilla:forage` | block | Plants foragers clear and harvest |
| `folkways_vanilla:fallen_logs` | block | Fallen logs, in addition to `#minecraft:logs` |
| `folkways_vanilla:fallen_log_decorations` | block | Cleared around fallen logs |
| `folkways_vanilla:husbandry_products` | item | Extra drops from culling (butcher perk) |

**Combat**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_vanilla:resident_enemies` | entity type | Mobs residents fight; includes `undead_resident_enemies` |
| `folkways_vanilla:patrol_targets` | entity type | Non-hostile mobs patrols treat as threats |
| `folkways_vanilla:ignored_resident_enemies` | entity type | Never fought; overrides both tags above |
| `folkways_vanilla:luminous_targets` | entity type | Spotted as if glowing |

**Building and repair**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_core:prospectable_minerals` | block | Ores the prospecting perk may find |
| `folkways_core:prospecting_stone` | block | Stone that counts for prospecting |
| `folkways_core:field_fence` | block | What a field fence may be built of, and what is taken down with it |
| `folkways_vanilla:damage_control_excluded` | block | Never recorded for repair |
| `folkways_vanilla:building/mine/{wood_structure,ore,access,work_rock,smelt_station,fuel,lamp}` | block | Mine style/mode/node readings: timber, ore veins, paths, work rock, smelt stations, fuel and lamps |
| `folkways_vanilla:building/mine/ore_items` | item | Ore items found in mine storage count as an ore store for prospecting |
| `folkways_vanilla:building/fish/{sort_station,preserve_station}` | block | W30 fishery processing stations for sorting and preserving works |
| `folkways_vanilla:building/fish/{saving_facility,lamp,seat,rail,flower,living_water}` | block | Fishery readings: preserving facilities and ice, lamps, seats, rail boundaries, flowers and living-water blocks |

**Extension mods**

| Tag | Kind | Purpose |
|---|---|---|
| `folkways_vanilla:cookery_sickles` | item | Sickles for the **Sickle** harvest method with Kaleidoscope Cookery |

Folkways also reads `c:foods`, `c:tools` and `c:tools/melee_weapon`.

## Config files

Server settings live in each world's `serverconfig/`. Two files are always written; the other four appear only when
the integration they belong to is installed and enabled
([Integrations](INTEGRATIONS.md#switching-integrations-off)):

- `folkways_core-server.toml`
- `folkways_vanilla-server.toml`
- `folkways_core-create-server.toml` — only with Create
- `folkways_vanilla-create-server.toml` — only with Create
- `folkways_core-tacz-server.toml` — only with TaCZ
- `folkways_core-chiselsandbits-server.toml` — only with Chisels & Bits

`[living] lifePreset` chooses the life preset (`QUIET`, `LIFE` or `BUSTLING`, default `LIFE`); the same choice is on
the game settings page, and a data pack that names one of the fields it decides keeps its own value.

Construction limits (`[blueprints]`), the builder's `perks.buildingHaste`, the paving speed
`navigation.fastWalkMultiplier` and the district settings under `[districts]` (including `maxDistrictCells`, default
4096 ground columns, the largest district whose subareas may be given a state) are in
`folkways_core-server.toml`. `buildings.scripts` chooses which completed-building scripts run (`ALL`, `SERVER` or
`OFF`), and `[scripts]` caps the memory each Starlark run may allocate. `buildings.tierLevels` maps space grade
tiers 0–4 to the external 0–2 facility level (default 0/0/1/1/2), and `buildings.levelOutputBonuses` sets the
main output count bonus at each level (default 0 / +10% / +20%, sharing the +40% facility-side output cap with
entries). `[quality]` sets the premium chance per facility level (`levelBaselines`, default 0.5% / 2% / 5%), the
cap on facility-side chance modifiers (`facilityBonusCap`, default +10 percentage points) and the ceiling from
every source together (`totalCap`, default 25%).

### `folkways_vanilla-server.toml`

A list under `perks` holds one entry per rank; an entry must be greater than 0 and at most 16, and a rank past the
end of the list counts as no change.

| Section | Key | Default | Range | What it sets |
|---|---|---|---|---|
| `immigration` | `enabled` | `true` | | Whether settlers gather outside colonies at all |
| `immigration` | `foodPerResident` | `8` | 1–256 | One resident's daily ration; a colony admits a newcomer only while its stored food covers (population + 1) times this |
| `immigration` | `settlerIntervalTicks` | `2400` | 20–1728000 | Day-time ticks one settler takes to gather at an empty colony; a colony of N takes (1 + N / 4) times this |
| `immigration` | `maxWaitingSettlers` | `5` | 1–64 | How many settlers may wait at one colony |
| `immigration` | `familyArrivalChance` | `0.2` | 0–1 | Chance of admitting two related settlers when both can be housed and fed |
| `immigration` | `cousinChance` | `0.25` | 0–1 | Chance a family pair are cousins rather than siblings |
| `damageControl` | `disabled` | `true` | | Damage control off for the whole game; the game settings page switches it at once |
| `damageControl` | `maxZoneCells` | `32768` | 1–262144 | Largest damage control zone, in cells |
| `damageControl` | `scanBudget` | `512` | 1–16384 | Cells inspected per colony per tick |
| `damageControl` | `concurrency` | `4` | 1–64 | Most residents suppressing fires at once in one colony |
| `zones` | `maxFishCells` | `4096` | 1–262144 | Largest fishing zone, in cells |
| `zones` | `maxPastureCells` | `1024` | 1–262144 | Largest pasture, in cells |
| `zones` | `maxFarmCells` | `4096` | 1–262144 | Largest field, in cells |
| `zones` | `maxForestryCells` | `4096` | 1–262144 | Largest forestry stand, in cells |
| `zones` | `maxMineCells` | `4096` | 1–262144 | Largest mine zone, in cells |
| `zones` | `forestryScanBudget` | `64` | 0–16384 | Stand cells examined per colony per forestry sweep |
| `zones` | `forestryMinStanding` | `1` | 0–256 | Fewest standing trees left after a harvest |
| `zones` | `maxGroundworkCells` | `16384` | 1–262144 | Largest groundwork box, in cells |
| `zones` | `maxPatrolPoints` | `32` | 2–256 | Most points of one patrol route |
| `zones` | `patrolWardRadius` | `16` | 1–128 | How far round a stop monsters stop spawning once a patroller stood watch |
| `zones` | `patrolWardTicks` | `2400` | 20–72000 | How long a stop stays warded, in ticks |
| `sentries` | `maxSentryCells` | `25` | 1–256 | Largest sentry zone, in cells |
| `sentries` | `defenderSightRadius` | `32` | 1–128 | Baseline sight before vigilance, eye height, brightness and gear |
| `sentries` | `sightHeightPerBlock` | `1.5` | 0–8 | Extra sight per block the observer's eyes are above the target's |
| `sentries` | `sightHeightLimit` | `16` | 0–64 | Largest eye-height difference counted for sight |
| `sentries` | `darkSightMultiplier` | `0.25` | 0–1 | Sight multiplier at zero target light |
| `sentries` | `darkSightLightLevel` | `4` | 0–14 | Target light at or below which the darkest factor applies |
| `sentries` | `fullSightLightLevel` | `12` | 1–15 | Target light at which darkness no longer reduces sight |
| `sentries` | `observationSightMultiplier` | `2.0` | 1–4 | Sight multiplier with the profile's observation item in the pack |
| `sentries` | `minimumSightRadius` | `3` | 1–16 | Minimum detection distance in darkness |
| `sentries` | `maximumSightRadius` | `128` | 1–128 | Hard cap on detection distances and entity scan bounds |
| `sentries` | `spottedTargetTtl` | `100` | 1–1200 | Maximum age of an observation, in ticks |
| `sentries` | `maxSpottedTargets` | `128` | 1–4096 | Most observations one colony keeps |
| `sentries` | `sentryCallRadius` | `48` | 1–256 | Largest distance from a sentry to a responding patroller |
| `sentries` | `sentryCallResponders` | `2` | 1–16 | Most responding patrollers per hostile |
| `sentries` | `sentryCallTicks` | `200` | 20–1200 | Longest one patrol diversion lasts, in ticks |
| `crafting` | `refusedRecipes` | 55 ids | | Recipes residents never craft, smelt or cut by, read when the server starts; the default is 7 wasteful recipes plus `minecraft:dye_<colour>_{wool,bed,carpet}` for all 16 colours |
| `perks` | `craftingHaste` | `1/1.15, 1/1.3, 1/1.5` | each > 0 and ≤ 16 | Crafter's quick hands |
| `perks` | `herdingHaste` | `1/1.1, 1/1.2, 1/1.35` | each > 0 and ≤ 16 | Herder's quick hands |
| `perks` | `farmingHaste` | `1/1.1, 1/1.2, 1/1.35` | each > 0 and ≤ 16 | Farmer's quick hands |
| `perks` | `forestryHaste` | `1/1.1, 1/1.2, 1/1.35` | each > 0 and ≤ 16 | Forester's quick hands |
| `perks` | `fishingHaste` | `0.9, 0.8, 0.7` | each > 0 and ≤ 16 | Fisher's quick hands |
| `navigation` | `pathSearchBudget` | `8.0` | 1.0–32.0 | Multiplier on vanilla's node-expansion budget for a resident's path search |
| `living` | `diningMealTicks` | `100` | 20–1200 | Ticks a resident spends eating a serving at a dining table |

### Integration settings

| File | Section | Key | Default | Range |
|---|---|---|---|---|
| `folkways_core-create-server.toml` | `labor` | `seatTicks` | `8` | 0–200 |
| `folkways_vanilla-create-server.toml` | `perks` | `conductingHaste` | `0.92, 0.84, 0.76, 0.68` | each > 0 and ≤ 16 |
| `folkways_vanilla-create-server.toml` | `perks` | `dispatchHaste` | `0.92, 0.85, 0.78, 0.72` | each > 0 and ≤ 16 |
| `folkways_vanilla-create-server.toml` | `labor` | `dispatchReachTicks` | `10` | 0–1200 |
| `folkways_core-tacz-server.toml` | | `allowedGuns` | empty, which allows any built-in TaCZ gun | |
| `folkways_core-tacz-server.toml` | | `rangeCap` | `24.0` | 1–128 |
| `folkways_core-tacz-server.toml` | | `gunRangeCaps` | `tacz:m1911=16`, `tacz:m870=12` | each `gun_id=blocks`, 1–128 |
| `folkways_core-chiselsandbits-server.toml` | | `decodeBytes` | `1048576` | 16384–8388608 |
| `folkways_core-chiselsandbits-server.toml` | | `materials` | `256` | 1–4096 |
| `folkways_core-chiselsandbits-server.toml` | | `processingMillis` | `1000` | 10–5000 |
| `folkways_core-chiselsandbits-server.toml` | | `blueprintReads` | `4096` | 1–65536 |
| `folkways_core-chiselsandbits-server.toml` | | `blueprintBytes` | `16777216` | 16384–67108864 |
| `folkways_core-chiselsandbits-server.toml` | | `blueprintMillis` | `500` | 10–5000 |

Startup switches for optional integrations live in `config/folkways_core-integrations.toml` on both sides
([Integrations](INTEGRATIONS.md#switching-integrations-off)).

### Client settings

Client settings live in `config/`.

`folkways_core-client.toml`:

| Section | Key | Default | What it sets |
|---|---|---|---|
| `book` | `itemSearchSyntax` | `JEI` | Picker search syntax: `JEI`, `EMI`, `REI` or `AE2`. Hover over the search box for the active syntax; saved item rules keep their meaning when you switch |
| `book` | `invertWheel` | `false` | Scrolling up draws what the wheel holds in instead of pushing it away |
| `book` | `rememberDrawingSettings` | `true` | Shown and toggled on the settings page; nothing reads it yet (see below) |
| `book` | `overlaysWithoutBook` | `false` | Keep drawing the colony you act for over the world with no book in hand |
| `book` | `edgeScrollCamera` | `false` | Pan from above with the screen edge or the arrow keys instead of W, A, S, D |
| `street` | `showStreetCrowd` | `true` | Draw the street crowd walkers over the world |
| `settings` | `lifePresetHintSeen` | `false` | Whether the one-line life preset hint has already been shown |

`folkways_talk-client.toml` has no sections; every key sits at its root:

| Key | Default | Range | What it sets |
|---|---|---|---|
| `residentTalk` | `true` | | Show resident conversations as speech bubbles |
| `generateWithAi` | `false` | | Send visible speakers' state to the jpi-mini profile chosen for resident talk |
| `maxConcurrentRequests` | `3` | 1–8 | AI requests at once |
| `dailyRequestCap` | `200` | 0–100000 | AI requests per day; 0 allows none |
| `fallbackToTemplates` | `true` | | Show templates when AI generation returns nothing usable |
| `generationWaitSeconds` | `8` | 1–30 | Longest real wait for a generation |

Three more files in `config/` are written by the game and are not meant to be edited by hand:

- `folkways-talk-memory.json` — remembered exchanges per pair of residents, keyed by
  `SHA-256(world + "|" + lower UUID + "|" + higher UUID)`; at most 5 exchanges per key and 200 keys in the file.
- `folkways-talk-usage.json` — the daily AI request counter: `day` (UTC `YYYY-MM-DD`) and `count`.
- `folkways-assistant.json` — assistant-only preferences; it now holds `autoApprove` alone, and the old `entries`
  and `selectedEntryId` fields are read only to migrate them.

`folkways-windows.properties` keeps window geometry. `folkways-drawing-settings.properties` is named here only for
older installs: no code reads or writes it, and the `rememberDrawingSettings` switch that would feed it is shown and
toggled on the settings page but has no reader, so the file never appears and the switch changes nothing yet.
