load("folkways_vanilla:field_fence.star", "CROPS")

# One line of a field district's stone wall, marked on the ground cells it stands on in the order they run.
accepts = ["path", "zone"]
knobs = [choice("crop", CROPS, default = "minecraft:wheat", icon = "minecraft:stone_brick_wall")]
lang = {
    "en_us": {"title": "Field wall", "crop": "Crop"},
    "zh_cn": {"title": "田地石墙", "crop": "作物"},
    "zh_hk": {"title": "田地石牆", "crop": "作物"},
    "zh_tw": {"title": "田地石牆", "crop": "作物"},
}

WALL = "minecraft:stone_brick_wall"

def draw(site):
    if site.path != None:
        points = site.path.points
    else:
        points = [point(0, 0, 0)]
    # A course beside a higher one rises to meet it, so the wall runs on unbroken up a slope.
    tops = {}
    for i in range(len(points)):
        p = points[i]
        top = p.y
        for j in [i - 1, i + 1]:
            if j >= 0 and j < len(points):
                q = points[j]
                if (q.x - p.x) * (q.x - p.x) + (q.z - p.z) * (q.z - p.z) == 1:
                    top = max(top, min(q.y, p.y + 3))
        tops[(p.x, p.z)] = top
    cells = {}
    for p in points:
        for y in range(p.y, tops[(p.x, p.z)] + 1):
            cells[point(p.x, y, p.z)] = WALL
    report("cells", len(cells))
    return [blocks("wall", cells)]
