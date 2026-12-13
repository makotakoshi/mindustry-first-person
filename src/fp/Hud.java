package fp;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.util.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.ui.*;

import static mindustry.Vars.*;

/** First-person HUD: crosshair, hit marker, damage flash, health/shield/ammo bars and the targeted enemy's health. */
public class Hud{
    /** 1 when one of our bullets hits, fades out; kill markers are red. */
    static float hit, kill, hurt;
    static float lastHealth = -1f;
    static int lastUnit = -1;

    static void init(){
        Events.on(UnitDamageEvent.class, e -> {
            if(!FpMod.enabled || e.bullet == null || player == null || e.bullet.owner != player.unit()) return;
            hit = 1f;
            if(e.unit.dead || e.unit.health <= 0f) kill = 1f;
        });
    }

    static void draw(Unit me){
        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight(), cx = w / 2f, cy = h / 2f;
        float d = Time.delta;
        hit = Math.max(0f, hit - d / 18f);
        kill = Math.max(0f, kill - d / 40f);
        hurt = Math.max(0f, hurt - d / 30f);

        //damage flash: compare health with last frame
        if(me.id != lastUnit){
            lastUnit = me.id;
            lastHealth = me.health;
        }
        if(me.health < lastHealth - 0.5f) hurt = Math.min(1f, hurt + 0.35f + (lastHealth - me.health) / me.maxHealth * 3f);
        lastHealth = me.health;

        Draw.proj(0, 0, w, h);

        if(hurt > 0f){
            float t = Math.max(w, h) * 0.08f;
            Draw.color(Color.scarlet, hurt * 0.35f);
            Fill.rect(cx, t / 2f, w, t);
            Fill.rect(cx, h - t / 2f, w, t);
            Fill.rect(t / 2f, cy, t, h);
            Fill.rect(w - t / 2f, cy, t, h);
        }

        //crosshair
        Draw.color(Color.white, 0.85f);
        float gap = 5f, len = 9f;
        Fill.rect(cx - gap - len / 2f, cy, len, 2f);
        Fill.rect(cx + gap + len / 2f, cy, len, 2f);
        Fill.rect(cx, cy - gap - len / 2f, 2f, len);
        Fill.rect(cx, cy + gap + len / 2f, 2f, len);
        Draw.color(Pal.accent);
        Fill.square(cx, cy, 1.5f);

        //hit marker: an X around the crosshair
        if(hit > 0f || kill > 0f){
            Draw.color(kill > 0f ? Color.scarlet : Color.white, Math.max(hit, kill));
            float r1 = 8f, r2 = 16f + kill * 6f;
            Lines.stroke(2.5f);
            for(int i = 0; i < 4; i++){
                float a = 45f + 90f * i;
                Lines.line(cx + Angles.trnsx(a, r1), cy + Angles.trnsy(a, r1), cx + Angles.trnsx(a, r2), cy + Angles.trnsy(a, r2));
            }
        }

        //own bars, bottom centre
        float bw = Math.min(420f, w * 0.3f), bh = 14f, by = 70f;
        bar(cx, by, bw, bh, me.health / me.maxHealth, Pal.health);
        if(me.shield > 0f) bar(cx, by + bh + 4f, bw, 6f, Math.min(me.shield / Math.max(me.maxHealth, 1f), 1f), Pal.shield);
        Fonts.outline.draw((int)me.health + " / " + (int)me.maxHealth, cx, by + 5f, Color.white, 0.9f, false, Align.center);

        //build hints
        String hint;
        if(FpBuild.block != null){
            hint = "[accent]" + FpBuild.block.localizedName + "[]" + (FpBuild.valid ? "" : " [scarlet](can't place)[]")
                + "   [lightgray]LMB place  |  R rotate  |  RMB cancel  |  MMB pick";
        }else{
            hint = "[lightgray]Hold Alt for the build menu  |  RMB deconstruct  |  MMB copy block";
        }
        Fonts.outline.draw(hint, cx, by - 22f, Color.white, 0.85f, false, Align.center);

        //targeted enemy: the one closest to the crosshair line, within weapon range
        Unit target = target(me);
        if(target != null){
            float tw = Math.min(320f, w * 0.22f), ty = h - 90f;
            Fonts.outline.draw(target.type.localizedName + (target.isBoss() ? " [scarlet](boss)" : ""), cx, ty + 26f, target.team.color, 1f, false, Align.center);
            bar(cx, ty, tw, 10f, target.health / target.maxHealth, Color.scarlet);
        }

        Draw.reset();
        Draw.flush();
        Draw.proj(Core.camera);
    }

    static void bar(float x, float y, float w, float h, float frac, Color color){
        Draw.color(0f, 0f, 0f, 0.55f);
        Fill.rect(x, y, w + 4f, h + 4f);
        Draw.color(color);
        float f = Mathf.clamp(frac);
        Fill.rect(x - w / 2f + w * f / 2f, y, w * f, h);
    }

    static @Nullable Unit target(Unit me){
        float range = Math.max(me.range(), 20f * tilesize) * 1.2f;
        Unit[] best = {null};
        float[] bestAngle = {6f};
        Groups.unit.each(u -> {
            if(u == me || u.team == me.team || u.dead || !u.within(me, range)) return;
            float diff = Angles.angleDist(me.angleTo(u), FpMod.yaw);
            //bigger units are easier to pick at the same distance
            float allowed = 3f + u.hitSize / Math.max(me.dst(u), 1f) * 57f;
            if(diff < Math.min(bestAngle[0], allowed)){
                bestAngle[0] = diff;
                best[0] = u;
            }
        });
        return best[0];
    }
}
