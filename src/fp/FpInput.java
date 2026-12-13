package fp;

import arc.*;
import arc.math.*;
import mindustry.gen.*;
import mindustry.input.*;


import static mindustry.Vars.*;

/**
 * The game's desktop input with movement replaced: WASD moves relative to where the camera faces, the unit turns
 * and aims along the view, and left click fires straight ahead. Everything else (hotkeys, menus) is vanilla.
 */
public class FpInput extends DesktopInput{
    @Override
    protected void updateMovement(Unit unit){
        float yaw = FpMod.yaw;
        float speed = unit.speed();
        float fx = Mathf.cosDeg(yaw), fy = Mathf.sinDeg(yaw);
        float forward = Core.input.axis(Binding.moveY), strafe = Core.input.axis(Binding.moveX);

        //forward vector, plus the right-hand vector (forward turned 90 degrees clockwise)
        movement.set(fx * forward + fy * strafe, fy * forward - fx * strafe);
        if(!movement.isZero()) movement.nor().scl(speed);

        boolean boosted = unit instanceof Mechc && unit.isFlying();
        unit.lookAt(yaw);
        unit.movePref(movement);

        //aim at a point straight ahead, at the unit's weapon range
        float range = Math.max(unit.range(), 8f * tilesize);
        float ax = unit.x + fx * range, ay = unit.y + fy * range;
        unit.aim(ax, ay, true);

        boolean shoot = FpMod.captured() && FpBuild.block == null && Core.input.keyDown(Binding.select) && !boosted;
        player.shooting = shoot;
        unit.controlWeapons(true, shoot);

        player.boosting = Core.input.keyDown(Binding.boost);
        player.mouseX = unit.aimX();
        player.mouseY = unit.aimY();
    }

    /** Vanilla world input (2D placing, breaking, camera) is locked; movement and building run here instead. */
    @Override
    public boolean locked(){
        return FpMod.enabled || super.locked();
    }

    @Override
    public void update(){
        //a block picked in the build menu (hold Alt to use it) becomes the first-person build block
        if(block != null){
            FpBuild.block = block;
            block = null;
        }
        super.update();
        block = null;

        if(!FpMod.enabled || player.dead() || state.isPaused() || Core.scene.hasField()) return;
        Unit unit = player.unit();
        updateMovement(unit);
        Core.camera.position.set(unit);
        FpBuild.update(unit);
    }
}
