package fp;

import arc.*;
import arc.input.*;
import arc.math.*;
import arc.util.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.input.*;
import mindustry.mod.*;

import static mindustry.Vars.*;

public class FpMod extends Mod{
    /** View direction in degrees: yaw like unit rotation (0 = +x), pitch up/down. */
    public static float yaw, pitch;
    public static boolean enabled;
    static final float sensitivity = 0.12f;

    static FpRenderer renderer;
    static FpInput fpInput;
    static InputHandler vanillaInput;

    @Override
    public void init(){
        if(headless) return;
        Events.on(ClientLoadEvent.class, e -> {
            renderer = new FpRenderer();
            renderer.init();
            fpInput = new FpInput();
            Hud.init();
        });
        Events.on(WorldLoadEvent.class, e -> {
            if(renderer != null) renderer.reset();
        });
        Events.on(TileChangeEvent.class, e -> {
            if(enabled && renderer != null) renderer.tileChanged(e.tile);
        });
        Events.on(StateChangeEvent.class, e -> {
            if(e.to == mindustry.core.GameState.State.menu) setEnabled(false);
        });

        Events.run(Trigger.update, FpMod::update);
        Events.run(Trigger.postDraw, () -> {
            if(enabled && player != null && player.unit() != null && !player.dead()) renderer.draw(player.unit());
        });
        Log.info("[First Person] ready: press F6 in a game to toggle");
    }

    static boolean captured(){
        return Mouse.captured || !Mouse.available;
    }

    static void setEnabled(boolean on){
        if(on == enabled || renderer == null) return;
        enabled = on;
        FpBuild.reset();
        if(on){
            Unit u = player.unit();
            yaw = u == null ? 90f : u.rotation;
            pitch = -8f;
            renderer.reset();
            vanillaInput = control.input;
            control.setInput(fpInput);
        }else{
            Mouse.release();
            if(vanillaInput != null && control.input == fpInput) control.setInput(vanillaInput);
            renderer.dispose();
        }
    }

    static void update(){
        if(renderer == null) return;
        boolean typing = Core.scene.getKeyboardFocus() instanceof arc.scene.ui.TextField;
        if(state.isGame() && !typing && Core.input.keyTap(KeyCode.f6)) setEnabled(!enabled);
        if(!enabled) return;
        if(!state.isGame()){
            setEnabled(false);
            return;
        }

        //free the mouse for menus, chat, dialogs, or while Left Alt is held
        boolean busy = Core.scene.hasDialog() || ui.chatfrag.shown() || ui.consolefrag.shown() || state.isPaused()
            || Core.input.keyDown(KeyCode.altLeft) || typing || player.dead();
        if(busy) Mouse.release();
        else Mouse.capture();

        float dx, dy;
        if(Mouse.captured){
            int[] d = Mouse.delta();
            dx = d[0];
            dy = d[1];
        }else if(!Mouse.available && !busy && Core.input.keyDown(KeyCode.mouseRight)){
            //fallback without cursor capture: drag with the right button (Arc's y is bottom-up)
            dx = Core.input.deltaX();
            dy = -Core.input.deltaY();
        }else{
            dx = dy = 0f;
        }
        yaw = (yaw - dx * sensitivity) % 360f;
        pitch = Mathf.clamp(pitch - dy * sensitivity, -80f, 80f);
    }
}
