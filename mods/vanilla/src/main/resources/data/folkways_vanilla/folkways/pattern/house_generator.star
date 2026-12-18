load("folkways_vanilla:house_kit.star", "house", "volume")

accepts = ["zone"]
footprint = footprint(width = (13, 48), depth = (13, 48), front = "street")
lang = {
    "en_us": {
        "title": "House generator",
        "error.house.size": "Mark a zone at least 13 by 13 blocks",
        "error.house.style": "Unknown house style",
    },
    "zh_cn": {
        "title": "住宅生成器",
        "error.house.size": "请标记至少 13 × 13 格的区域",
        "error.house.style": "未知的住宅风格",
    },
    "zh_hk": {
        "title": "住宅生成器",
        "error.house.size": "請標記至少 13 × 13 格的區域",
        "error.house.style": "未知的住宅風格",
    },
    "zh_tw": {
        "title": "住宅生成器",
        "error.house.size": "請標記至少 13 × 13 格的區域",
        "error.house.style": "未知的住宅風格",
    },
}

# The minimal structural catalog per slot. The pattern and the reloadable config share these ids; the config
# carries every weight, and a missing count (direct pattern call) falls back to the conservative baseline unit.
STYLE_IDS = ["timber", "jp", "med", "hui", "nordic", "desert", "tropical"]
ROOF_UNITS = ["gable", "hip", "shed", "flat"]
WING_UNITS = ["none", "left", "right"]
PORCH_UNITS = ["none", "canopy"]
FACADE_UNITS = ["plain", "trimmed"]
DETAIL_UNITS = ["none", "chimney"]

def choose(site, slot, units, fallback):
    weights = {}
    total = 0
    for unit in units:
        weight = site.count(slot + "." + unit)
        weights[unit] = weight
        total += weight
    if total <= 0:
        picked = fallback
    else:
        picked = site.pick(weights)
    report(slot, picked)
    return picked

# The timber palette is the first style and must stay unchanged so frozen timber houses redraw identically.
def timber_style(roof, facade, porch):
    style = {
        "base_height": 1,
        "base": ["minecraft:cobblestone"],
        "floor": ["minecraft:spruce_planks"],
        "entry_step": None,
        "wall": ["minecraft:white_concrete"],
        "roof": ["minecraft:bricks"],
        "beam": ["minecraft:stripped_dark_oak_log"],
        "ridge": ["minecraft:bricks"],
        "waist": None,
        "cornice": None,
        "corner_post": None,
        "rafter": None,
        "eave_bracket": None,
        "window": "minecraft:glass_pane",
        "window_type": "pane",
        "window_hood": None,
        "window_sill": None,
        "window_size": (1, 2),
        "window_y": 1,
        "door": "minecraft:spruce_door",
        "door_frame": None,
        "door_canopy": None,
        "door_canopy_support": None,
        "door_hood": None,
        "cap_left": "minecraft:spruce_slab[type=bottom]",
        "cap_right": "minecraft:spruce_slab[type=bottom]",
        "pitch": (1, 1),
        "roof_type": roof,
        "gable_type": "plain",
        "eaves": 1,
        "storey_height": 5,
        "bed": "minecraft:red_bed",
        "storage": "minecraft:barrel",
        "decoration": "minecraft:bookshelf",
        "table": "minecraft:spruce_fence",
        "tabletop": "minecraft:spruce_pressure_plate",
        "carpet": "minecraft:red_carpet",
        "lamp": "minecraft:lantern",
    }
    if facade == "trimmed":
        style["window_hood"] = "minecraft:spruce_slab[type=bottom]"
        style["window_sill"] = "minecraft:spruce_slab[type=bottom]"
    if porch == "canopy":
        style["door_canopy"] = "minecraft:spruce_slab[type=bottom]"
        style["door_canopy_support"] = "minecraft:spruce_fence"
    return style

# Each further style reuses the palette and block vocabulary of the existing residential style of the same id and
# the house kit's shared structural fields. No new blocks or assets are introduced.
def style_for(style_id, roof, facade, porch):
    if style_id == "timber":
        return timber_style(roof, facade, porch)
    style = timber_style(roof, facade, porch)
    if style_id == "jp":
        style["base"] = ["minecraft:deepslate_bricks"]
        style["wall"] = ["minecraft:white_concrete"]
        style["roof"] = ["minecraft:deepslate_tiles"]
        style["ridge"] = ["minecraft:deepslate_tiles"]
        style["door"] = "minecraft:birch_door"
        style["window"] = "minecraft:oak_trapdoor"
        style["window_type"] = "shutter"
        style["cornice"] = "minecraft:deepslate_tile_slab[type=bottom]"
        style["gable_type"] = "overhang"
        trim = "minecraft:deepslate_tile_slab[type=bottom]"
        post = "minecraft:dark_oak_fence"
    elif style_id == "med":
        style["base"] = ["minecraft:smooth_sandstone"]
        style["wall"] = ["minecraft:smooth_quartz"]
        style["roof"] = ["minecraft:bricks"]
        style["ridge"] = ["minecraft:bricks"]
        style["beam"] = ["minecraft:stripped_spruce_log"]
        style["door"] = "minecraft:spruce_door"
        style["cornice"] = "minecraft:brick_slab[type=bottom]"
        style["gable_type"] = "overhang"
        trim = "minecraft:brick_slab[type=bottom]"
        post = "minecraft:spruce_fence"
    elif style_id == "hui":
        style["base"] = ["minecraft:stone_bricks"]
        style["wall"] = ["minecraft:white_concrete"]
        style["roof"] = ["minecraft:deepslate_tiles"]
        style["ridge"] = ["minecraft:deepslate_tiles"]
        style["door"] = "minecraft:spruce_door"
        style["window"] = "minecraft:oak_trapdoor"
        style["window_type"] = "shutter"
        style["cornice"] = "minecraft:deepslate_tile_slab[type=bottom]"
        trim = "minecraft:deepslate_tile_slab[type=bottom]"
        post = "minecraft:dark_oak_fence"
    elif style_id == "nordic":
        style["base"] = ["minecraft:mossy_cobblestone"]
        style["wall"] = ["minecraft:spruce_log"]
        style["roof"] = ["minecraft:dark_oak_planks"]
        style["ridge"] = ["minecraft:dark_oak_planks"]
        style["beam"] = ["minecraft:stripped_spruce_log"]
        style["door"] = "minecraft:spruce_door"
        style["gable_type"] = "overhang"
        trim = "minecraft:spruce_slab[type=bottom]"
        post = "minecraft:spruce_fence"
    elif style_id == "desert":
        style["base"] = ["minecraft:sandstone"]
        style["wall"] = ["minecraft:mud_bricks"]
        style["roof"] = ["minecraft:smooth_sandstone"]
        style["ridge"] = ["minecraft:smooth_sandstone"]
        style["beam"] = ["minecraft:stripped_acacia_log"]
        style["floor"] = ["minecraft:acacia_planks"]
        style["door"] = "minecraft:acacia_door"
        style["cornice"] = "minecraft:smooth_sandstone_slab[type=bottom]"
        trim = "minecraft:smooth_sandstone_slab[type=bottom]"
        post = "minecraft:acacia_fence"
    elif style_id == "tropical":
        style["base"] = ["minecraft:mossy_cobblestone"]
        style["wall"] = ["minecraft:stripped_bamboo_block"]
        style["roof"] = ["minecraft:bamboo_mosaic"]
        style["ridge"] = ["minecraft:bamboo_mosaic"]
        style["beam"] = ["minecraft:stripped_mangrove_log"]
        style["floor"] = ["minecraft:jungle_planks"]
        style["door"] = "minecraft:jungle_door"
        style["cornice"] = "minecraft:bamboo_mosaic_slab[type=bottom]"
        style["gable_type"] = "overhang"
        trim = "minecraft:bamboo_mosaic_slab[type=bottom]"
        post = "minecraft:mangrove_fence"
    else:
        return style
    style["cap_left"] = trim
    style["cap_right"] = trim
    if facade == "trimmed":
        style["window_hood"] = trim
        style["window_sill"] = trim
    if porch == "canopy":
        style["door_canopy"] = trim
        style["door_canopy_support"] = post
    return style

def wing_parts(room, style, side):
    x = -2 if side == "left" else room.width
    wing = volume(room, x, 0, 2, width = 2, height = 3, depth = 5)
    return [
        part("wing_base", wing.at(y = -1).sized(height = 1), style["base"]),
        part("wing_wall", hollow(wing), style["wall"]),
        part("wing_roof", box(wing.at(y = 3).sized(height = 1)), style["roof"], fit = "stepped"),
    ]

def chimney_parts(room, style):
    key = {"#": style["base"][0], "T": style["roof"][0]}
    short = piece(key = key, layers = [["#"], ["#"], ["#"], ["#"], ["#"], ["T"]])
    tall = piece(key = key, layers = [["#"], ["#"], ["#"], ["#"], ["#"], ["#"], ["#"], ["T"]])
    return [
        stamp("chimney", variants([tall, short]),
            volume(room, 2, 6, 4, width = 1, height = 8, depth = 1), fit = "start", labels = ["detail"]),
    ]

def draw(site):
    zone = site.zone
    if zone.width < 13 or zone.depth < 13:
        reject("error.house.size")
    style_id = site.choice("style")
    if style_id not in STYLE_IDS:
        reject("error.house.style")
    roof = choose(site, "roof", ROOF_UNITS, "gable")
    wing = choose(site, "wing", WING_UNITS, "none")
    porch = choose(site, "porch", PORCH_UNITS, "none")
    facade = choose(site, "facade", FACADE_UNITS, "plain")
    detail = choose(site, "detail", DETAIL_UNITS, "none")
    report("style", style_id)
    room = site.settle(zone.sized(width = 9, depth = 9, height = 1, anchor = "center", parity = "world_low"),
        at = "median", offset = 1)
    style = style_for(style_id, roof, facade, porch)
    out = house(site, room, style, 3, 2)
    if wing != "none":
        out += wing_parts(room, style, wing)
    if detail == "chimney":
        out += chimney_parts(room, style)
    return out
