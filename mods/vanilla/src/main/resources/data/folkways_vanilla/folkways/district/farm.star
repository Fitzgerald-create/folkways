layer = "base"
field = "folkways_vanilla:farm"
# A fence round the field's edge, with a gate wherever a road meets it. The painter picks its style, or none.
fence = "district_field_fence"
crossings = {"street": "district_field_gate"}
knobs = [
    choice("crop", [
        "minecraft:wheat",
        "minecraft:carrots",
        "minecraft:potatoes",
        "minecraft:beetroots",
    ], default = "minecraft:wheat", icon = "minecraft:wheat_seeds"),
    choice("fence", [
        option("folkways_vanilla:district_field_fence", icon = "minecraft:oak_fence"),
        option("folkways_vanilla:district_field_wall", icon = "minecraft:stone_brick_wall"),
        option("folkways_core:none", icon = "minecraft:barrier"),
    ], default = "folkways_vanilla:district_field_fence", icon = "minecraft:oak_fence"),
]
lang = {
    "en_us": {
        "crop": "Crop",
        "fence": "Outline",
        "fence.folkways_vanilla:district_field_fence": "Log posts and rails",
        "fence.folkways_vanilla:district_field_wall": "Stone wall",
        "fence.folkways_core:none": "No outline",
    },
    "zh_cn": {
        "crop": "作物",
        "fence": "轮廓",
        "fence.folkways_vanilla:district_field_fence": "原木立柱与栏杆",
        "fence.folkways_vanilla:district_field_wall": "石墙",
        "fence.folkways_core:none": "不设轮廓",
    },
    "zh_hk": {
        "crop": "作物",
        "fence": "輪廓",
        "fence.folkways_vanilla:district_field_fence": "原木立柱與欄杆",
        "fence.folkways_vanilla:district_field_wall": "石牆",
        "fence.folkways_core:none": "不設輪廓",
    },
    "zh_tw": {
        "crop": "作物",
        "fence": "輪廓",
        "fence.folkways_vanilla:district_field_fence": "原木立柱與欄杆",
        "fence.folkways_vanilla:district_field_wall": "石牆",
        "fence.folkways_core:none": "不設輪廓",
    },
}
