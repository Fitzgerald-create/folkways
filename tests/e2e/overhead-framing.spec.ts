import { expect, test } from "@playwright/test";
import {
  defineTask,
  input,
  javaTask,
  screen,
  tick,
  type MinecraftClient,
  type MinecraftServer,
} from "@izakyl/blockwright-minecraft";
import { waitForGroundedPlayer } from "../shared/colony/colony-founding";
import { BUDGET } from "../shared/harness/budgets";
import { launchPair, type E2EPair } from "../shared/harness/pair";
import { newRunId } from "../shared/harness/run-id";
import { frames, screenName } from "../shared/harness/bw-helpers";
import { mustCommand } from "../shared/ui/world-ui";
import { foundBookColony, layFloor, tapV } from "../shared/combat/overhead";
import { createMarkedZone, markBox, setBookGesture } from "../shared/ui/zone-tools";

const KEY_ESCAPE = 256;
/** The view column's way back to where the player stands, in every language the four lang files carry. */
const HERE = /^(Back to where I stand|回到我站的地方)$/;
/** The column's way into the book, in every language the four lang files carry. */
const IN_BOOK = /^(Show in the book|在书中查看|在書中查看)$/;

type Vec = { x: number; y: number; z: number };

type ViewReading = {
  active: boolean;
  framing: boolean;
  x: number;
  y: number;
  z: number;
  yaw: number;
  pitch: number;
  focusPresent: boolean;
  focusX: number;
  focusY: number;
  focusZ: number;
  columnShown: boolean;
  columnSize: number;
  columnChosen: number;
  columnId: string;
  columnTitle: string;
  columnHasBounds: boolean;
  eyePresent: boolean;
  eyeX: number;
  eyeY: number;
  eyeZ: number;
};

type ZoneReading = { id: string; delegation: string; min: number[]; max: number[] };

type PixelReading = {
  present: boolean;
  x: number;
  y: number;
  freeLeft: number;
  freeTop: number;
  freeRight: number;
  freeBottom: number;
};

type CornerReading = {
  allPresent: boolean;
  worst: number;
  freeLeft: number;
  freeTop: number;
  freeRight: number;
  freeBottom: number;
};

test("a right click on bare ground opens the view's own column and leaves the camera alone; Escape takes the column first and the view last",
  async ({}, testInfo) => {
    test.setTimeout(BUDGET.quick);
    const run = newRunId();
    let pair: E2EPair | undefined;

    try {
      pair = await launchPair({
        config: "blockwright.toml",
        server: { instance: `overhead-column-server-${run}` },
        client: { instance: `overhead-column-client-${run}` },
      });
      const { server, client } = pair;
      const player = await waitForGroundedPlayer(server);
      const origin: Vec = {
        x: Math.round(player.pos.x) + 4,
        y: Math.round(player.pos.y),
        z: Math.round(player.pos.z) + 4,
      };
      await prepareGround(server, origin);
      await foundBookColony(server, client, player.name, origin, 2);

      await tapV(client);
      const viewport = await screen.waitFor(client, "OverheadScreen", { timeoutMs: 8_000 });
      await frames(client, 4);
      const before = await view(client);
      expect(before.active, "V opens the view from above").toBe(true);
      expect(before.columnShown, "no column stands before a right click").toBe(false);

      const centre = { x: Math.floor(viewport.width / 2), y: Math.floor(viewport.height / 2) };
      // A right click with something still in the book's hand puts it away and opens nothing; the next one opens
      // the column. Either way the camera stays where it was until a column is opened.
      let opened: ViewReading | undefined;
      const attempts: ViewReading[] = [];
      for (let attempt = 0; attempt < 3 && !opened; attempt++) {
        await input.click(client, centre, { button: "right" });
        for (let read = 0; read < 4; read++) {
          const sample = await view(client);
          attempts.push(sample);
          if (sample.columnShown) {
            opened = sample;
            break;
          }
          await frames(client, 1);
        }
      }
      expect(opened, "a right click on bare ground opens the view's own column").toBeTruthy();
      for (const sample of attempts.filter((one) => !one.columnShown)) {
        expect(distance(sample, before), "a right click that opens nothing must not move the camera")
          .toBeLessThan(0.01);
        expect(turned(sample, before), "a right click that opens nothing must not turn the camera")
          .toBeLessThan(0.01);
      }
      expect(opened!.columnHasBounds, "nothing of the colony's is under the pointer").toBe(false);
      expect(opened!.columnTitle, "the column says what it is about").not.toBe("");
      expect(opened!.framing, "nothing is framed: there is nothing there to frame").toBe(false);
      expect(distance(opened!, before), "opening the view's column must not move the camera").toBeLessThan(0.01);
      expect(turned(opened!, before), "opening the view's column must not turn the camera").toBeLessThan(0.01);

      const widgets = await screen.widgets(client);
      const labels = widgets.map((widget: any) => (widget.label ?? "").trim());
      expect(labels.some((label: string) => HERE.test(label)),
        "the view's column offers the way back to where the player stands").toBe(true);

      // The column's one act on the camera: it glides to where the player stands, carried by the frame.
      const here = widgets.find((widget: any) => HERE.test((widget.label ?? "").trim()));
      await screen.clickWidget(client, { label: here.label });
      const gliding = await view(client);
      expect(gliding.framing, "the way back to the player is a glide, not a jump").toBe(true);
      await expect.poll(async () => (await view(client)).framing, {
        timeout: 10_000,
        message: "the glide must land",
      }).toBe(false);
      const glided = await view(client);
      expect(distance(glided, before), "the glide moved the camera").toBeGreaterThan(0.5);
      expect(glided.eyePresent).toBe(true);
      expect(Math.hypot(glided.focusX - glided.eyeX, glided.focusY - glided.eyeY, glided.focusZ - glided.eyeZ),
        "the glide ends looking at where the player stands").toBeLessThan(1.5);

      // Escape takes one step at a time: the column first, the view only once nothing else is left.
      await pressEscape(client);
      await frames(client, 3);
      const columnTaken = await view(client);
      expect(columnTaken.columnShown, "Escape takes the column away first").toBe(false);
      expect(columnTaken.active, "the view stays open while it has a step left to take").toBe(true);
      expect(screenName(await screen.current(client))).toContain("OverheadScreen");

      let left = false;
      for (let step = 0; step < 4 && !left; step++) {
        await pressEscape(client);
        await frames(client, 3);
        const shown = screenName(await screen.current(client)) ?? "";
        expect(shown, "Escape inside the view must never open the game's own menu").not.toMatch(/Pause|GameMenu/);
        left = !(await view(client)).active;
      }
      expect(left, "Escape with nothing left to take back leaves the view").toBe(true);
    } catch (error) {
      pair?.failing(error);
      throw error;
    } finally {
      await pair?.teardown(testInfo);
    }
  });

test("a right click on a zone opens a column about it, and the camera glides until the whole zone is in view",
  async ({}, testInfo) => {
    test.setTimeout(BUDGET.quick);
    const run = newRunId();
    let pair: E2EPair | undefined;

    try {
      pair = await launchPair({
        config: "blockwright.toml",
        server: { instance: `overhead-framing-server-${run}` },
        client: { instance: `overhead-framing-client-${run}` },
      });
      const { server, client } = pair;
      const player = await waitForGroundedPlayer(server);
      const origin: Vec = {
        x: Math.round(player.pos.x) + 4,
        y: Math.round(player.pos.y),
        z: Math.round(player.pos.z) + 4,
      };
      await prepareGround(server, origin);
      await foundBookColony(server, client, player.name, origin, 2);

      // A zone drawn with the book from the player's own eyes, before the view from above is opened.
      await setBookGesture(server, client, player.name, "box");
      const near: Vec = { x: origin.x + 2, y: origin.y - 1, z: origin.z + 2 };
      const far: Vec = { x: origin.x + 9, y: origin.y - 1, z: origin.z + 9 };
      const standAt: Vec = { x: near.x + 0.5, y: origin.y, z: near.z + 0.5 };
      await markBox(server, client, player.name, standAt, near, far);
      await createMarkedZone(server, client, player.name, standAt, "farm");
      await tick.sprint(server, 10);
      await expect.poll(async () => (await zones(client)).length, {
        timeout: 20_000,
        message: "the client must be told of the zone the book drew",
      }).toBeGreaterThan(0);
      const zone = (await zones(client))[0];
      // The range a framing is asked for: the zone's cells, whole blocks.
      const box = {
        minX: zone.min[0], minY: zone.min[1], minZ: zone.min[2],
        maxX: zone.max[0] + 1, maxY: zone.max[1] + 1, maxZ: zone.max[2] + 1,
      };
      const middle: Vec = {
        x: (box.minX + box.maxX) / 2,
        y: (box.minY + box.maxY) / 2,
        z: (box.minZ + box.maxZ) / 2,
      };

      await tapV(client);
      await screen.waitFor(client, "OverheadScreen", { timeoutMs: 8_000 });
      await frames(client, 4);

      const pixel = await pixelOf(client, middle);
      expect(pixel.present, "the zone's middle must show in the view").toBe(true);
      expect(pixel.x, "the click must not land on the view's own controls").toBeGreaterThan(pixel.freeLeft);
      expect(pixel.x).toBeLessThan(pixel.freeRight);
      expect(pixel.y).toBeGreaterThan(pixel.freeTop);
      expect(pixel.y).toBeLessThan(pixel.freeBottom);

      const before = await view(client);
      // A right click with something still in the book's hand puts it away and opens nothing; the next one opens
      // the column. Either way the camera stays where it was until a column is opened.
      let opened: ViewReading | undefined;
      for (let attempt = 0; attempt < 3 && !opened; attempt++) {
        await input.click(client, { x: Math.round(pixel.x), y: Math.round(pixel.y) }, { button: "right" });
        for (let read = 0; read < 4; read++) {
          const sample = await view(client);
          if (sample.columnShown) {
            opened = sample;
            break;
          }
          await frames(client, 1);
        }
      }
      expect(opened, "a right click on the zone opens a column about it").toBeTruthy();
      expect(opened!.columnId, "the column is about the zone under the pointer").toBe(zone.id);
      expect(opened!.columnHasBounds, "the column knows the range it is about").toBe(true);
      expect(opened!.columnTitle, "the column says what it is about").not.toBe("");
      expect(opened!.framing, "the camera is carried by the frame, not set down at once").toBe(true);

      const track: ViewReading[] = [];
      for (let read = 0; read < 12; read++) {
        const sample = await view(client);
        track.push(sample);
        if (!sample.framing) {
          break;
        }
        await frames(client, 1);
      }
      await expect.poll(async () => (await view(client)).framing, {
        timeout: 10_000,
        message: "the framing must land",
      }).toBe(false);
      const settled = await view(client);
      expect(distance(settled, before), "framing the zone moved the camera").toBeGreaterThan(1);
      const between = track.filter((sample) => distance(sample, before) > 0.05 && distance(sample, settled) > 0.05);
      expect(between.length, "the camera glides: it is seen between where it was and where it ends")
        .toBeGreaterThan(0);
      expect(settled.focusPresent).toBe(true);
      expect(Math.hypot(settled.focusX - middle.x, settled.focusY - middle.y, settled.focusZ - middle.z),
        "the camera ends looking at the zone's middle").toBeLessThan(1.5);

      const corners = await cornersIn(client, box);
      expect(corners.allPresent, "every corner of the zone is in front of the camera").toBe(true);
      expect(corners.worst,
        "the whole zone is inside the room the view's own controls leave free").toBeLessThanOrEqual(0);

      // The column's way into the book opens the book and nothing else: the camera is left exactly where it was.
      const widgets = await screen.widgets(client);
      const inBook = widgets.find((widget: any) => IN_BOOK.test((widget.label ?? "").trim()));
      expect(inBook, "the column offers the book").toBeTruthy();
      await screen.clickWidget(client, { label: inBook.label });
      await tick.sprint(server, 5);
      await expect.poll(async () => {
        const shown = screenName(await screen.current(client)) ?? "";
        return shown !== "" && !shown.includes("OverheadScreen");
      }, { timeout: 10_000, message: "the book opens over the view" }).toBe(true);
      const read = await view(client);
      expect(read.columnShown, "the column gives way to the book").toBe(false);
      expect(distance(read, settled), "opening the book from the column must not move the camera")
        .toBeLessThan(0.05);
      expect(turned(read, settled), "opening the book from the column must not turn the camera")
        .toBeLessThan(0.05);
    } catch (error) {
      pair?.failing(error);
      throw error;
    } finally {
      await pair?.teardown(testInfo);
    }
  });

async function prepareGround(server: MinecraftServer, origin: Vec) {
  await mustCommand(server, "difficulty peaceful");
  await mustCommand(server, "gamerule doMobSpawning false");
  await layFloor(server, { x: origin.x - 12, z: origin.z - 8 }, { x: origin.x + 14, z: origin.z + 18 }, origin.y,
    "minecraft:smooth_stone");
}

async function view(client: MinecraftClient): Promise<ViewReading> {
  return client.run(READ_VIEW);
}

async function zones(client: MinecraftClient): Promise<ZoneReading[]> {
  return client.run(READ_ZONES);
}

async function pixelOf(client: MinecraftClient, at: Vec): Promise<PixelReading> {
  return client.run(PIXEL_OF, at);
}

async function cornersIn(client: MinecraftClient, box: {
  minX: number; minY: number; minZ: number; maxX: number; maxY: number; maxZ: number;
}): Promise<CornerReading> {
  return client.run(CORNERS, box);
}

async function pressEscape(client: MinecraftClient) {
  await input.key(client, { keyCode: KEY_ESCAPE, action: "press" });
  await input.key(client, { keyCode: KEY_ESCAPE, action: "release" });
}

function distance(a: Pick<ViewReading, "x" | "y" | "z">, b: Pick<ViewReading, "x" | "y" | "z">) {
  return Math.hypot(a.x - b.x, a.y - b.y, a.z - b.z);
}

function turned(a: Pick<ViewReading, "yaw" | "pitch">, b: Pick<ViewReading, "yaw" | "pitch">) {
  return Math.abs(((a.yaw - b.yaw + 540) % 360) - 180) + Math.abs(a.pitch - b.pitch);
}

const READ_VIEW = defineTask<void, ViewReading>({
  name: "folkways.overhead-framing.read-view",
  side: "client",
  source: javaTask({
    imports: [
      "java.util.LinkedHashMap",
      "net.minecraft.client.Minecraft",
      "io.github.izakyl.folkways.core.front.client.Overhead",
    ],
    body: `
var result=new LinkedHashMap<String,Object>();
var state=Overhead.camera().orElse(null);
result.put("active",state!=null);
result.put("framing",Overhead.framing());
if(state==null){result.put("x",0.0);result.put("y",0.0);result.put("z",0.0);result.put("yaw",0.0);result.put("pitch",0.0);
result.put("focusPresent",false);result.put("focusX",0.0);result.put("focusY",0.0);result.put("focusZ",0.0);}
else{var p=state.position();result.put("x",p.x);result.put("y",p.y);result.put("z",p.z);
result.put("yaw",state.yaw());result.put("pitch",state.pitch());
var focus=state.focus().orElse(null);result.put("focusPresent",focus!=null);
result.put("focusX",focus==null?0.0:focus.x);result.put("focusY",focus==null?0.0:focus.y);result.put("focusZ",focus==null?0.0:focus.z);}
var column=Overhead.column().orElse(null);
result.put("columnShown",column!=null);
result.put("columnSize",column==null?0:column.size());
result.put("columnChosen",column==null?0:column.chosen());
result.put("columnId",column==null||column.id()==null?"":column.id().toString());
result.put("columnTitle",column==null?"":column.title().getString());
result.put("columnHasBounds",column!=null&&column.bounds().isPresent());
var player=Minecraft.getInstance().player;
result.put("eyePresent",player!=null);
result.put("eyeX",player==null?0.0:player.getEyePosition().x);
result.put("eyeY",player==null?0.0:player.getEyePosition().y);
result.put("eyeZ",player==null?0.0:player.getEyePosition().z);
return result;`,
  }),
});

const READ_ZONES = defineTask<void, ZoneReading[]>({
  name: "folkways.overhead-framing.read-zones",
  side: "client",
  source: javaTask({
    imports: [
      "java.util.ArrayList",
      "java.util.List",
      "java.util.Map",
      "io.github.izakyl.folkways.core.front.client.ColonyHighlightState",
    ],
    body: `
var zones=new ArrayList<Object>();
for(var zone:ColonyHighlightState.zones()){
  var min=zone.min();var max=zone.max();
  zones.add(Map.of("id",zone.id().toString(),"delegation",zone.delegation().toString(),
    "min",List.of(min.getX(),min.getY(),min.getZ()),"max",List.of(max.getX(),max.getY(),max.getZ())));
}
return zones;`,
  }),
});

const PIXEL_OF = defineTask<Vec, PixelReading>({
  name: "folkways.overhead-framing.pixel-of",
  side: "client",
  source: javaTask({
    imports: [
      "java.util.LinkedHashMap",
      "net.minecraft.client.Minecraft",
      "net.minecraft.world.phys.Vec3",
      "io.github.izakyl.folkways.core.front.client.Overhead",
    ],
    body: `
var args=Args.of(ctx);
var world=new Vec3(args.number("x"),args.number("y"),args.number("z"));
var pixel=Overhead.projection(Minecraft.getInstance()).point(world).orElse(null);
var free=Overhead.free();
var result=new LinkedHashMap<String,Object>();
result.put("present",pixel!=null);
result.put("x",pixel==null?-1.0:pixel.x());
result.put("y",pixel==null?-1.0:pixel.y());
result.put("freeLeft",(double)free.left());
result.put("freeTop",(double)free.top());
result.put("freeRight",(double)free.right());
result.put("freeBottom",(double)free.bottom());
return result;`,
  }),
});

const CORNERS = defineTask<{
  minX: number; minY: number; minZ: number; maxX: number; maxY: number; maxZ: number;
}, CornerReading>({
  name: "folkways.overhead-framing.corners",
  side: "client",
  source: javaTask({
    imports: [
      "java.util.LinkedHashMap",
      "net.minecraft.client.Minecraft",
      "net.minecraft.world.phys.Vec3",
      "io.github.izakyl.folkways.core.front.client.Overhead",
    ],
    body: `
var args=Args.of(ctx);
double minX=args.number("minX"),minY=args.number("minY"),minZ=args.number("minZ");
double maxX=args.number("maxX"),maxY=args.number("maxY"),maxZ=args.number("maxZ");
var projection=Overhead.projection(Minecraft.getInstance());
var free=Overhead.free();
boolean allPresent=true;double worst=-1.0E9;
for(double x:new double[]{minX,maxX}){for(double y:new double[]{minY,maxY}){for(double z:new double[]{minZ,maxZ}){
  var pixel=projection.point(new Vec3(x,y,z)).orElse(null);
  if(pixel==null){allPresent=false;continue;}
  double over=Math.max(Math.max(free.left()-pixel.x(),pixel.x()-free.right()),
    Math.max(free.top()-pixel.y(),pixel.y()-free.bottom()));
  worst=Math.max(worst,over);
}}}
var result=new LinkedHashMap<String,Object>();
result.put("allPresent",allPresent);
result.put("worst",allPresent?worst:1.0E9);
result.put("freeLeft",(double)free.left());
result.put("freeTop",(double)free.top());
result.put("freeRight",(double)free.right());
result.put("freeBottom",(double)free.bottom());
return result;`,
  }),
});
