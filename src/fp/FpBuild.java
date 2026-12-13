package fp;

import arc.*;
import arc.input.*;
import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.input.*;
import mindustry.core.*;
import mindustry.world.*;

import static mindustry.Vars.*;

/**
 * Building in first person. The crosshair ray is marched through the 3D world until it hits the ground or a block;
 * blocks are placed on the free tile just in front of what you're looking at, like in a voxel game.
 * LMB place (hold and sweep for lines), R / scroll rotate, RMB cancel or deconstruct, MMB copy the block you look at.
 */
public class FpBuild{
    static @Nullable Block block;
    /** Extra rotation on top of the one from the view direction. */
    static int rotOffset;
    static int px = -1, py = -1, lastX = -1, lastY = -1;
    static boolean valid;
    static @Nullable Building aimed;
    static final Vec3 ray = new Vec3(), prev = new Vec3();

    static boolean captured(){
        return FpMod.captured();
    }

    static int rotation(){
        int view = Mathf.mod(Math.round(FpMod.yaw / 90f), 4);
        return Mathf.mod(view + rotOffset, 4);
    }

    static float surface(Tile t){
        if(t.build != null) return FpRenderer.height(t.build.block);
        if(t.block().solid && t.block().isStatic()) return 20f;
        return 0f;
    }

    /** Finds what the crosshair points at; sets aimed and the placement tile. */
    static void raycast(Unit me){
        aimed = null;
        px = py = -1;
        if(FpMod.renderer == null) return;
        var cam = FpMod.renderer.cam;
        float max = buildingRange + 3f * tilesize, step = 1f;
        ray.set(cam.position);
        prev.set(ray);
        for(float t = 0; t < max; t += step){
            ray.set(cam.direction).scl(t).add(cam.position);
            Tile tile = world.tileWorld(ray.x, ray.y);
            if(tile == null) return;
            if(ray.z <= surface(tile)){
                aimed = tile.build;
                //place on the empty spot the ray was in just before (on the ground if it came straight down)
                Vec3 spot = ray.z <= 0.01f && tile.build == null && !tile.solid() ? ray : prev;
                setPlace(spot.x, spot.y);
                return;
            }
            prev.set(ray);
        }
    }

    static void setPlace(float x, float y){
        float off = block == null ? 0f : block.offset;
        px = World.toTile(x - off);
        py = World.toTile(y - off);
    }

    static float placeX(){
        return px * tilesize + (block == null ? 0f : block.offset);
    }

    static float placeY(){
        return py * tilesize + (block == null ? 0f : block.offset);
    }

    static void update(Unit me){
        if(block != null && !block.isPlaceable()) block = null;
        raycast(me);

        valid = block != null && px >= 0 && me.canBuild()
            && Build.validPlace(block, me.team, px, py, block.rotate ? rotation() : 0)
            && me.within(placeX(), placeY(), buildingRange);

        if(!FpMod.captured() || Core.scene.hasDialog() || Core.scene.hasField()) return;

        if(Core.input.keyTap(KeyCode.r)) rotOffset++;
        float scroll = Core.input.axisTap(Binding.rotate);
        if(scroll != 0) rotOffset += (int)Math.signum(scroll);

        if(Core.input.keyTap(Binding.pick) && aimed != null && aimed.block.isPlaceable()){
            block = aimed.block;
            rotOffset = block.rotate ? aimed.rotation - Mathf.mod(Math.round(FpMod.yaw / 90f), 4) : 0;
        }

        if(block != null){
            if(Core.input.keyTap(Binding.deselect)){
                block = null;
                return;
            }
            boolean held = Core.input.keyDown(Binding.select);
            if(held && valid && (Core.input.keyTap(Binding.select) || px != lastX || py != lastY)){
                me.addBuild(new BuildPlan(px, py, block.rotate ? rotation() : 0, block, block.lastConfig));
                lastX = px;
                lastY = py;
            }
            if(!held) lastX = lastY = -1;
        }else if(Core.input.keyDown(Binding.breakBlock) && aimed != null && me.canBuild()){
            Tile t = aimed.tile;
            if(Build.validBreak(me.team, t.x, t.y) && me.within(aimed, buildingRange)
                && !queuedBreak(me, t)){
                me.addBuild(new BuildPlan(t.x, t.y));
            }
        }
    }

    static boolean queuedBreak(Unit me, Tile t){
        for(var p : me.plans()) if(p.breaking && p.x == t.x && p.y == t.y) return true;
        return false;
    }

    static void reset(){
        block = null;
        rotOffset = 0;
        aimed = null;
        px = py = lastX = lastY = -1;
    }
}
