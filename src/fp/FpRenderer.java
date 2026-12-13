package fp;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.graphics.Camera;
import arc.graphics.g3d.*;
import arc.graphics.gl.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.entities.bullet.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.world.*;
import mindustry.world.blocks.*;
import mindustry.world.blocks.defense.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.distribution.*;
import mindustry.world.blocks.environment.*;
import mindustry.world.blocks.storage.*;
import mindustry.world.meta.*;

import static mindustry.Vars.*;

/**
 * Draws the world in 3D from the player's eyes. World x/y stay as they are and z is height, in world units (8 per tile).
 * Static geometry (floors, ores, walls, buildings) is built into meshes per chunk and only rebuilt when a tile changes;
 * units and bullets are drawn every frame as camera-facing sprites. Every texture comes from the game's atlas, so
 * modded content shows up with no extra work.
 */
public class FpRenderer{
    static final int chunk = 16;
    /** Floats per vertex: x, y, z, packed colour, u, v. */
    static final int stride = 6;
    static final float drawDist = 110f * tilesize, fogStart = 60f * tilesize;
    static final int buildsPerFrame = 4;

    final Camera3D cam = new Camera3D();
    Shader shader;
    Mesh dynamicMesh;
    static final int maxDynamic = 6 * 4000;

    Chunk[][] chunks = new Chunk[0][0];
    int cw, ch;
    final ObjectMap<Texture, FloatSeq> groups = new ObjectMap<>();
    final Color fog = new Color();
    final FxBatch fx = new FxBatch();
    final Vec3 dir3 = new Vec3(), toCam = new Vec3(), width3 = new Vec3();
    final Vec3 billX = new Vec3(), billY = new Vec3(), flatX = new Vec3(1f, 0f, 0f), flatY = new Vec3(0f, 1f, 0f);

    /** The game's own 2D drawing of the buildings around the player, captured every frame and used for box tops. */
    FrameBuffer live;
    static final int liveSize = 2048;
    static final float liveArea = 80f * tilesize;
    float liveX, liveY;
    final FloatSeq liveData = new FloatSeq(4096);

    static class Chunk{
        boolean dirty = true;
        final Seq<Mesh> meshes = new Seq<>();
        final Seq<Texture> textures = new Seq<>();
        final IntSeq counts = new IntSeq();
        @Nullable Mesh liveMesh;
        int liveCount;

        void dispose(){
            if(liveMesh != null) liveMesh.dispose();
            liveMesh = null;
            liveCount = 0;
            for(Mesh m : meshes) m.dispose();
            meshes.clear();
            textures.clear();
            counts.clear();
        }
    }

    void init(){
        shader = new Shader("""
            attribute vec4 a_position;
            attribute vec4 a_color;
            attribute vec2 a_texCoord0;
            uniform mat4 u_proj;
            uniform vec3 u_campos;
            uniform float u_live;
            uniform vec2 u_origin;
            uniform float u_area;
            varying vec4 v_col;
            varying vec2 v_tex;
            varying float v_dist;
            void main(){
                v_col = a_color;
                v_tex = u_live > 0.5 ? (a_position.xy - u_origin) / u_area : a_texCoord0;
                v_dist = distance(a_position.xyz, u_campos);
                gl_Position = u_proj * a_position;
            }
            """, """
            uniform sampler2D u_texture;
            uniform vec4 u_fog;
            uniform float u_fogStart;
            uniform float u_fogEnd;
            uniform float u_live;
            varying vec4 v_col;
            varying vec2 v_tex;
            varying float v_dist;
            void main(){
                if(u_live > 0.5 && (v_tex.x < 0.0 || v_tex.y < 0.0 || v_tex.x > 1.0 || v_tex.y > 1.0)) discard;
                vec4 c = texture2D(u_texture, v_tex) * v_col;
                if(c.a < 0.35) discard;
                float f = clamp((v_dist - u_fogStart) / (u_fogEnd - u_fogStart), 0.0, 1.0);
                gl_FragColor = vec4(mix(c.rgb, u_fog.rgb, f), 1.0);
            }
            """);
        dynamicMesh = new Mesh(false, maxDynamic, 0, VertexAttribute.position3, VertexAttribute.color, VertexAttribute.texCoords);
        live = new FrameBuffer(liveSize, liveSize);
        cam.fov = 75f;
        cam.near = 1.5f;
        cam.far = drawDist + 40f;
    }

    void reset(){
        for(Chunk[] row : chunks) for(Chunk c : row) if(c != null) c.dispose();
        cw = Mathf.ceil(world.width() / (float)chunk);
        ch = Mathf.ceil(world.height() / (float)chunk);
        chunks = new Chunk[cw][ch];
    }

    /** A tile changed: rebuild its chunk, and neighbours' chunks when it sits on an edge (their wall sides may show now). */
    void tileChanged(Tile tile){
        if(chunks.length == 0 || tile == null) return;
        int size = tile.build != null ? tile.block().size : 1;
        int off = -(size - 1) / 2 - 1;
        for(int dx = off; dx <= off + size + 1; dx++){
            for(int dy = off; dy <= off + size + 1; dy++){
                int cx = (tile.x + dx) / chunk, cy = (tile.y + dy) / chunk;
                if(cx >= 0 && cy >= 0 && cx < cw && cy < ch && chunks[cx][cy] != null) chunks[cx][cy].dirty = true;
            }
        }
    }

    void dispose(){
        for(Chunk[] row : chunks) for(Chunk c : row) if(c != null) c.dispose();
        chunks = new Chunk[0][0];
    }

    // ---- drawing ----

    void draw(Unit me){
        if(chunks.length == 0 || cw != Mathf.ceil(world.width() / (float)chunk) || ch != Mathf.ceil(world.height() / (float)chunk)) reset();

        captureLive(me);

        float eye = eyeHeight(me);
        cam.resize(Core.graphics.getWidth(), Core.graphics.getHeight());
        cam.position.set(me.x, me.y, eye);
        float yaw = FpMod.yaw, pitch = FpMod.pitch;
        cam.direction.set(Mathf.cosDeg(pitch) * Mathf.cosDeg(yaw), Mathf.cosDeg(pitch) * Mathf.sinDeg(yaw), Mathf.sinDeg(pitch));
        cam.up.set(0f, 0f, 1f);
        cam.update();

        //sky / fog colour from the map's lighting and background
        fog.set(state.rules.lighting ? state.rules.ambientLight : Color.valueOf("4a5565")).a(1f);
        if(state.rules.lighting) fog.lerp(Color.black, 0.2f);
        else fog.set(0.55f, 0.62f, 0.72f, 1f);

        Draw.flush();
        Gl.clearColor(fog.r, fog.g, fog.b, 1f);
        Gl.clear(Gl.colorBufferBit | Gl.depthBufferBit);
        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
        Gl.disable(Gl.cullFace);
        Gl.disable(Gl.blend);

        shader.bind();
        shader.setUniformMatrix4("u_proj", cam.combined.val);
        shader.setUniformf("u_campos", cam.position.x, cam.position.y, cam.position.z);
        shader.setUniformf("u_fog", fog.r, fog.g, fog.b, 1f);
        shader.setUniformf("u_fogStart", fogStart);
        shader.setUniformf("u_fogEnd", drawDist);
        shader.setUniformi("u_texture", 0);

        shader.setUniformf("u_live", 0f);
        drawChunks(me);
        drawLive(me);
        drawDynamic(me);
        drawSolids(me);
        drawBuild(me);
        drawFx(me);

        Gl.disable(Gl.depthTest);
        Gl.enable(Gl.blend);
        Gl.blendFunc(Gl.srcAlpha, Gl.oneMinusSrcAlpha);

        Hud.draw(me);
    }

    /** Draws the buildings around the player with the game's own renderer into {@link #live}: animations, turret aim, items, damage. */
    void captureLive(Unit me){
        Camera c = Core.camera;
        float px = c.position.x, py = c.position.y, pw = c.width, ph = c.height;

        //snap to whole texels so the texture doesn't shimmer as you move
        float texel = liveArea / liveSize;
        liveX = Mathf.floor((me.x - liveArea / 2f) / texel) * texel;
        liveY = Mathf.floor((me.y - liveArea / 2f) / texel) * texel;

        c.position.set(liveX + liveArea / 2f, liveY + liveArea / 2f);
        c.width = c.height = liveArea;
        c.update();

        Draw.flush();
        live.begin(Color.clear);
        Draw.proj(c);
        Draw.sort(true);
        renderer.blocks.processBlocks();
        renderer.blocks.drawBlocks();
        Draw.reset();
        Draw.flush();
        Draw.sort(false);
        live.end();

        c.position.set(px, py);
        c.width = pw;
        c.height = ph;
        c.update();
        Draw.proj(c);
    }

    void drawLive(Unit me){
        shader.setUniformf("u_live", 1f);
        shader.setUniformf("u_origin", liveX, liveY);
        shader.setUniformf("u_area", liveArea);
        live.getTexture().bind(0);
        int range = Mathf.ceil(liveArea / 2f / (chunk * tilesize)) + 1;
        int pcx = (int)(me.x / tilesize) / chunk, pcy = (int)(me.y / tilesize) / chunk;
        for(int cx = Math.max(pcx - range, 0); cx <= Math.min(pcx + range, cw - 1); cx++){
            for(int cy = Math.max(pcy - range, 0); cy <= Math.min(pcy + range, ch - 1); cy++){
                Chunk c = chunks[cx][cy];
                if(c == null || c.liveMesh == null) continue;
                c.liveMesh.render(shader, Gl.triangles, 0, c.liveCount);
            }
        }
        shader.setUniformf("u_live", 0f);
    }

    float eyeHeight(Unit u){
        float ground = Math.max(u.hitSize * 0.7f, 5f);
        return Mathf.lerp(ground, 34f + u.hitSize * 0.5f, u.elevation);
    }

    void drawChunks(Unit me){
        int built = 0;
        float r = chunk * tilesize * 0.75f;
        int range = Mathf.ceil(drawDist / (chunk * tilesize)) + 1;
        int pcx = (int)(me.x / tilesize) / chunk, pcy = (int)(me.y / tilesize) / chunk;
        for(int cx = Math.max(pcx - range, 0); cx <= Math.min(pcx + range, cw - 1); cx++){
            for(int cy = Math.max(pcy - range, 0); cy <= Math.min(pcy + range, ch - 1); cy++){
                float mx = (cx + 0.5f) * chunk * tilesize, my = (cy + 0.5f) * chunk * tilesize;
                if(Mathf.dst(mx, my, me.x, me.y) > drawDist + r) continue;
                if(!cam.frustum.containsSphere(Tmp.v31.set(mx, my, 10f), r + 20f)) continue;

                Chunk c = chunks[cx][cy];
                if(c == null) c = chunks[cx][cy] = new Chunk();
                if(c.dirty && built < buildsPerFrame){
                    build(c, cx, cy);
                    built++;
                }
                for(int i = 0; i < c.meshes.size; i++){
                    c.textures.get(i).bind(0);
                    c.meshes.get(i).render(shader, Gl.triangles, 0, c.counts.get(i));
                }
            }
        }
    }

    // ---- chunk geometry ----

    void build(Chunk c, int cx, int cy){
        c.dispose();
        c.dirty = false;
        for(var e : groups) e.value.clear();
        liveData.clear();

        int x0 = cx * chunk, y0 = cy * chunk;
        for(int x = x0; x < Math.min(x0 + chunk, world.width()); x++){
            for(int y = y0; y < Math.min(y0 + chunk, world.height()); y++){
                Tile tile = world.tile(x, y);
                if(tile == null) continue;
                addTile(tile);
            }
        }

        for(var e : groups){
            FloatSeq data = e.value;
            if(data.isEmpty()) continue;
            int verts = data.size / stride;
            Mesh mesh = new Mesh(true, verts, 0, VertexAttribute.position3, VertexAttribute.color, VertexAttribute.texCoords);
            mesh.setVertices(data.items, 0, data.size);
            c.meshes.add(mesh);
            c.textures.add(e.key);
            c.counts.add(verts);
        }
        if(!liveData.isEmpty()){
            c.liveCount = liveData.size / stride;
            c.liveMesh = new Mesh(true, c.liveCount, 0, VertexAttribute.position3, VertexAttribute.color, VertexAttribute.texCoords);
            c.liveMesh.setVertices(liveData.items, 0, liveData.size);
        }
    }

    void addTile(Tile tile){
        float x = tile.worldx() - tilesize / 2f, y = tile.worldy() - tilesize / 2f, s = tilesize;
        Floor floor = tile.floor();
        Block block = tile.block();

        //floor, slightly lower for deep liquids
        float fz = floor.isDeep() ? -2f : floor.isLiquid ? -0.8f : 0f;
        floorQuad(variant(floor, tile), x, y, s, fz, 1f);
        if(tile.overlay() != Blocks.air && tile.overlay() != null) floorQuad(variant(tile.overlay(), tile), x, y, s, fz + 0.06f, 1f);

        if(block == Blocks.air) return;

        if(tile.build != null){
            if(!tile.isCenter()) return;
            float size = block.size * tilesize;
            float bx = tile.build.x - size / 2f, by = tile.build.y - size / 2f;
            float h = height(block);
            box(block.fullIcon, bx, by, size, h, true);
            //live top just above the static one: the shader fills it from the captured 2D frame (and drops it out of range)
            float lz = h + 0.08f, white = Color.toFloatBits(1f, 1f, 1f, 1f);
            quad(liveData, bx, by, lz, bx + size, by, lz, bx + size, by + size, lz, bx, by + size, lz, white, 0f, 0f, 1f, 1f);
            return;
        }

        if(block instanceof StaticWall || block.solid){
            //static walls: random-ish height per tile so cliffs look natural; sides only where they show
            float h = 16f + Mathf.randomSeed(tile.pos(), 0, 8);
            TextureRegion region = variant(block, tile);
            box(region, x, y, s, h, false, tile);
        }else if(block instanceof Prop || block.breakable){
            //boulders and other props: small blocks
            box(variant(block, tile), x + 1f, y + 1f, s - 2f, 4f, true);
        }
    }

    static TextureRegion variant(Block b, Tile tile){
        TextureRegion[] v = b.variantRegions();
        if(v != null && v.length > 0){
            TextureRegion r = v[Mathf.randomSeed(tile.pos(), 0, Math.max(0, v.length - 1))];
            if(r != null && r.found()) return r;
        }
        return b.fullIcon;
    }

    /** How tall a building is drawn. */
    static float height(Block b){
        float s = b.size * tilesize;
        if(b instanceof Wall) return 14f + b.size * 2f;
        if(b instanceof Conveyor || b instanceof Duct || b instanceof StackConveyor || b instanceof Junction || b instanceof Sorter
            || b instanceof OverflowGate || b instanceof Router && b.size == 1 || b instanceof ItemBridge || b instanceof DuctBridge) return 2.5f;
        if(b instanceof CoreBlock) return s * 0.75f;
        if(b instanceof BaseTurret) return 4f + s * 0.45f;
        if(b.group == BlockGroup.liquids && b.size == 1) return 3f;
        if(b.group == BlockGroup.power && b.size == 1) return 6f;
        return Math.max(5f, s * 0.55f);
    }

    FloatSeq group(Texture t){
        FloatSeq s = groups.get(t);
        if(s == null) groups.put(t, s = new FloatSeq(4096));
        return s;
    }

    void floorQuad(TextureRegion r, float x, float y, float s, float z, float shade){
        float c = Color.toFloatBits(shade, shade, shade, 1f);
        FloatSeq g = group(r.texture);
        quad(g, x, y, z, x + s, y, z, x + s, y + s, z, x, y + s, z, c, r.u, r.v2, r.u2, r.v);
    }

    void box(TextureRegion r, float x, float y, float s, float h, boolean allSides){
        box(r, x, y, s, h, allSides, null);
    }

    /** A box with the sprite on top and darker copies of it on the sides. With a wall tile, hidden sides are skipped. */
    void box(TextureRegion r, float x, float y, float s, float h, boolean allSides, @Nullable Tile wall){
        FloatSeq g = group(r.texture);
        float top = Color.toFloatBits(1f, 1f, 1f, 1f);
        quad(g, x, y, h, x + s, y, h, x + s, y + s, h, x, y + s, h, top, r.u, r.v2, r.u2, r.v);

        float north = Color.toFloatBits(0.78f, 0.78f, 0.8f, 1f), south = Color.toFloatBits(0.58f, 0.58f, 0.62f, 1f);
        float east = Color.toFloatBits(0.7f, 0.7f, 0.72f, 1f), west = Color.toFloatBits(0.64f, 0.64f, 0.67f, 1f);
        if(allSides || open(wall, 0, -1)) quad(g, x, y, 0, x + s, y, 0, x + s, y, h, x, y, h, south, r.u, r.v2, r.u2, r.v);
        if(allSides || open(wall, 0, 1)) quad(g, x + s, y + s, 0, x, y + s, 0, x, y + s, h, x + s, y + s, h, north, r.u, r.v2, r.u2, r.v);
        if(allSides || open(wall, 1, 0)) quad(g, x + s, y, 0, x + s, y + s, 0, x + s, y + s, h, x + s, y, h, east, r.u, r.v2, r.u2, r.v);
        if(allSides || open(wall, -1, 0)) quad(g, x, y + s, 0, x, y, 0, x, y, h, x, y + s, h, west, r.u, r.v2, r.u2, r.v);
    }

    static boolean open(@Nullable Tile wall, int dx, int dy){
        if(wall == null) return true;
        Tile n = world.tile(wall.x + dx, wall.y + dy);
        return n == null || !(n.block() instanceof StaticWall) || n.build != null;
    }

    /** Two triangles; the texture's u/v span from (u1, v1) at the first corner to (u2, v2) at the third. */
    static void quad(FloatSeq g, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3, float x4, float y4, float z4,
                     float color, float u1, float v1, float u2, float v2){
        vert(g, x1, y1, z1, color, u1, v1);
        vert(g, x2, y2, z2, color, u2, v1);
        vert(g, x3, y3, z3, color, u2, v2);
        vert(g, x1, y1, z1, color, u1, v1);
        vert(g, x3, y3, z3, color, u2, v2);
        vert(g, x4, y4, z4, color, u1, v2);
    }

    static void vert(FloatSeq g, float x, float y, float z, float c, float u, float v){
        g.add(x, y, z);
        g.add(c, u, v);
    }

    // ---- units and bullets ----

    void drawDynamic(Unit me){
        for(var e : groups) e.value.clear();
        //camera's right-hand direction, so sprites face the viewer the right way round
        float rx = Mathf.sinDeg(FpMod.yaw), ry = -Mathf.cosDeg(FpMod.yaw);


        for(var e : groups){
            FloatSeq data = e.value;
            if(data.isEmpty()) continue;
            e.key.bind(0);
            int max = maxDynamic * stride;
            for(int off = 0; off < data.size; off += max){
                int n = Math.min(max, data.size - off);
                dynamicMesh.setVertices(data.items, off, n);
                dynamicMesh.render(shader, Gl.triangles, 0, n / stride);
            }
        }
    }

    /**
     * Turret heads and units as stacked sprites: the top-down sprite drawn as a pile of flat layers, darker towards
     * the bottom, which reads as a solid 3D shape from any angle. Turret heads sit above their base and turn and
     * recoil with the real turret; units turn with their real rotation.
     */
    void drawSolids(Unit me){
        fx.proj(cam.combined);
        fx.solidShader = shader;
        Draw.batch(fx, () -> {
            float range2 = (liveArea / 2f) * (liveArea / 2f);
            Groups.build.each(b -> {
                if(!(b instanceof Turret.TurretBuild t) || !(b.block instanceof Turret tb) || !tb.region.found()) return;
                if(b.dst2(me) > range2) return;
                float base = height(tb) + 0.1f, s = tb.size * tilesize;
                float thick = 2f + s * 0.18f;
                stack(tb.region, b.x + t.recoilOffset.x, b.y + t.recoilOffset.y, tb.region.width * Draw.scl, tb.region.height * Draw.scl,
                    t.drawrot(), base, thick, Mathf.clamp(Mathf.ceil(thick / 0.22f), 8, 48), Color.white, b.team.color, 0f);
            });

            Groups.unit.each(u -> {
                if(u == me || !u.isAdded() || !u.within(me, drawDist)) return;
                TextureRegion r = u.type.fullIcon;
                if(r == null || !r.found()) return;
                float w = r.width * Draw.scl, h = r.height * Draw.scl;
                float z = u.elevation * (28f + u.hitSize * 0.4f) + 0.3f;
                float thick = Mathf.clamp(u.hitSize * 0.45f, 2.5f, 22f);
                stack(r, u.x, u.y, w, h, u.rotation - 90f, z, thick, Mathf.clamp(Mathf.ceil(thick / 0.25f), 10, 72),
                    Color.white, u.team.color, u.hitTime > 0f ? 0.5f : 0f);
            });
            Draw.flush();
        });
        fx.solidShader = null;
        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
    }

    /** Ghost of the block about to be placed, the build queue, and the building about to be deconstructed. */
    void drawBuild(Unit me){
        fx.proj(cam.combined);
        Draw.batch(fx, () -> {
            for(var plan : me.plans()){
                if(plan.breaking){
                    Building b = world.build(plan.x, plan.y);
                    if(b != null) ghost(b.block.fullIcon, b.x, b.y, 0f, b.block.size, height(b.block) + 0.6f, Tmp.c3.set(Color.scarlet).a(0.35f));
                }else if(plan.block != null && !(world.build(plan.x, plan.y) instanceof ConstructBlock.ConstructBuild)){
                    ghost(plan.block.fullIcon, plan.drawx(), plan.drawy(), plan.block.rotate ? plan.rotation * 90f : 0f, plan.block.size,
                        height(plan.block), Tmp.c3.set(Pal.accent).a(0.3f));
                }
            }
            Block block = FpBuild.block;
            if(block != null && FpBuild.px >= 0){
                ghost(block.fullIcon, FpBuild.placeX(), FpBuild.placeY(), block.rotate ? FpBuild.rotation() * 90f : 0f, block.size,
                    height(block), Tmp.c3.set(FpBuild.valid ? Pal.place : Pal.remove).a(0.5f));
            }else if(block == null && FpBuild.aimed != null && FpBuild.captured()){
                Building b = FpBuild.aimed;
                //thin outline on the top of whatever you're looking at
                Draw.color(Core.input.keyDown(mindustry.input.Binding.breakBlock) ? Pal.remove : Color.white, 0.6f);
                fx.map(b.x, b.y, b.x, b.y, height(b.block) + 0.7f, flatX, flatY);
                Lines.stroke(0.8f);
                Lines.square(b.x, b.y, b.block.size * tilesize / 2f);
            }
            Draw.reset();
            Draw.flush();
        });
        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
    }

    void ghost(TextureRegion r, float x, float y, float rot, int size, float h, Color color){
        int layers = 4;
        float w = size * tilesize;
        for(int i = 0; i < layers; i++){
            float f = (i + 1f) / layers;
            Draw.color(color.r, color.g, color.b, color.a * (i == layers - 1 ? 1.6f : 0.6f));
            fx.map(x, y, x, y, h * f + 0.2f, flatX, flatY);
            Draw.rect(r, x, y, w, w, rot);
        }
        //edges so it reads as a box
        Draw.color(color.r, color.g, color.b, Math.min(1f, color.a * 2f));
        Lines.stroke(0.7f);
        fx.map(x, y, x, y, 0.3f, flatX, flatY);
        Lines.square(x, y, w / 2f);
        fx.map(x, y, x, y, h + 0.3f, flatX, flatY);
        Lines.square(x, y, w / 2f);
        Draw.color();
    }

    /** Draws a sprite as `layers` flat copies from z to z + thick. */
    void stack(TextureRegion r, float x, float y, float w, float h, float rot, float z, float thick, int layers, Color base, Color team, float flash){
        for(int i = 0; i < layers; i++){
            float f = layers == 1 ? 1f : i / (layers - 1f);
            float shade = 0.5f + 0.5f * f;
            Tmp.c2.set(base).lerp(team, 0.12f).mul(shade, shade, shade, 1f);
            if(flash > 0f) Tmp.c2.lerp(Color.white, flash);
            Draw.color(Tmp.c2);
            fx.map(x, y, x, y, z + thick * f, flatX, flatY);
            Draw.rect(r, x, y, w, h, rot);
        }
        Draw.color();
    }

    /**
     * Bullets, effects (explosions, muzzle flashes, hit sparks), fires and puddles, drawn by the game's own code through
     * {@link FxBatch}. Upright things face the camera; offsets towards or away from the camera are squashed (k) so
     * a bullet flying away reads as a short streak and a ring explosion as a slightly flattened circle.
     */
    void drawFx(Unit me){
        float rx = Mathf.sinDeg(FpMod.yaw), ry = -Mathf.cosDeg(FpMod.yaw);
        float fwx = Mathf.cosDeg(FpMod.yaw), fwy = Mathf.sinDeg(FpMod.yaw);

        fx.proj(cam.combined);
        Draw.batch(fx, () -> {
            Groups.draw.each(d -> {
                if(!(d instanceof EffectState || d instanceof Bullet || d instanceof Fire || d instanceof Puddle)) return;
                if(!d.within(me, drawDist * 0.8f)) return;

                if(d instanceof Puddle){
                    //flat on the ground
                    fx.map(d.getX(), d.getY(), d.getX(), d.getY(), 0.15f, flatX, flatY);
                }else if(d instanceof Bullet b){
                    //beam ribbon: lengthwise along the real travel direction, widthwise turned to face the camera.
                    float rot = b.rotation(), cos = Mathf.cosDeg(rot), sin = Mathf.sinDeg(rot);
                    float z = heightOf(d);
                    dir3.set(cos, sin, 0f);
                    toCam.set(cam.position).sub(b.x, b.y, z);
                    width3.set(dir3).crs(toCam);
                    if(width3.len2() < 0.0001f) width3.set(0f, 0f, 1f);
                    width3.nor();
                    //2D offset (x, y) = a*dir + b*normal  ->  a*dir3 + b*width3
                    billX.set(dir3).scl(cos).mulAdd(width3, -sin);
                    billY.set(dir3).scl(sin).mulAdd(width3, cos);
                    fx.map(b.x, b.y, b.x, b.y, z, billX, billY);
                }else{
                    float k = 0.85f;
                    billX.set(rx * rx, rx * ry, fwx * k);
                    billY.set(ry * rx, ry * ry, fwy * k);
                    fx.map(d.getX(), d.getY(), d.getX(), d.getY(), heightOf(d), billX, billY);
                }
                Draw.reset();
                d.draw();
                Draw.reset();
            });
            Draw.flush();
        });
        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
    }

    /** How high above the ground a bullet or effect is: from its shooter when that is a flying unit. */
    float heightOf(Drawc d){
        if(d instanceof Bullet b){
            if(b.owner instanceof Unit u) return 4f + u.elevation * (28f + u.hitSize * 0.4f);
            if(b.owner instanceof Building) return 9f;
            return 6f;
        }
        if(d instanceof Fire) return 3f;
        return 7f;
    }

    /** An upright sprite turned to face the camera (rotating about the vertical axis only). */
    void billboard(TextureRegion r, float x, float y, float z, float w, float h, float rx, float ry, float color){
        FloatSeq g = group(r.texture);
        float hw = w / 2f;
        quad(g, x - rx * hw, y - ry * hw, z, x + rx * hw, y + ry * hw, z, x + rx * hw, y + ry * hw, z + h, x - rx * hw, y - ry * hw, z + h,
            color, r.u, r.v2, r.u2, r.v);
    }
}
