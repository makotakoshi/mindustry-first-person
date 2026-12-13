package fp;

import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.graphics.g3d.*;
import arc.math.*;
import arc.math.geom.*;

/**
 * Takes ordinary 2D draw calls (what the game's effects and bullets do in their draw()) and puts them in 3D.
 * A 2D point (x, y) becomes center + (x - cx) * axisX + (y - cy) * axisY, so any mapping can be set per object:
 * a camera-facing billboard, the ground plane, or something in between. Vertices are transformed as they are added,
 * so the mapping can change between objects without a flush.
 */
public class FxBatch extends Batch{
    final VertexBatch3D batch = new VertexBatch3D(6000, false, true, 1);
    final float[] vertex = new float[6];
    final Vec3 center = new Vec3(), axisX = new Vec3(), axisY = new Vec3();
    float cx, cy;
    /** When set: draw with this shader and write depth (solid stacked sprites); otherwise translucent effects. */
    @arc.util.Nullable arc.graphics.gl.Shader solidShader;

    void proj(Mat3D mat){
        batch.proj(mat);
    }

    /** 2D point (cx, cy) maps to the 3D point; 2D offsets map along the two axes. */
    void map(float cx, float cy, float x, float y, float z, Vec3 ax, Vec3 ay){
        this.cx = cx;
        this.cy = cy;
        center.set(x, y, z);
        axisX.set(ax);
        axisY.set(ay);
    }

    @Override
    protected void flush(){
        if(lastTexture == null || batch.getNumVertices() == 0) return;
        Gl.enable(Gl.blend);
        (blending == null ? Blending.normal : blending).apply();
        lastTexture.bind(0);
        if(solidShader != null){
            Gl.depthMask(true);
            batch.flush(Gl.triangles, solidShader);
        }else{
            Gl.depthMask(false);
            batch.flush(Gl.triangles);
            Gl.depthMask(true);
        }
        idx = 0;
    }

    @Override
    protected void setBlending(Blending blending){
        if(blending != this.blending) flush();
        this.blending = blending;
    }

    void checkFlush(){
        if(batch.getNumVertices() >= batch.getMaxVertices() - 6) flush();
    }

    @Override
    protected void draw(TextureRegion region, float x, float y, float originX, float originY, float width, float height, float rotation){
        if(region.texture != lastTexture){
            flush();
            lastTexture = region.texture;
        }
        checkFlush();

        float wx = x + originX, wy = y + originY;
        float fx = -originX, fy = -originY, fx2 = width - originX, fy2 = height - originY;
        float cos = Mathf.cosDeg(rotation), sin = Mathf.sinDeg(rotation);

        float x1 = cos * fx - sin * fy + wx, y1 = sin * fx + cos * fy + wy;
        float x2 = cos * fx - sin * fy2 + wx, y2 = sin * fx + cos * fy2 + wy;
        float x3 = cos * fx2 - sin * fy2 + wx, y3 = sin * fx2 + cos * fy2 + wy;
        float x4 = x1 + (x3 - x2), y4 = y3 - (y2 - y1);

        float u = region.u, v = region.v2, u2 = region.u2, v2 = region.v, c = colorPacked;
        vertex(x2, y2, c, u, v2);
        vertex(x1, y1, c, u, v);
        vertex(x3, y3, c, u2, v2);
        vertex(x4, y4, c, u2, v);
        vertex(x3, y3, c, u2, v2);
        vertex(x1, y1, c, u, v);
    }

    @Override
    protected void draw(Texture texture, float[] v, int offset, int count){
        if(texture != lastTexture){
            flush();
            lastTexture = texture;
        }
        for(int i = offset; i < offset + count; i += SpriteBatch.SPRITE_SIZE){
            checkFlush();
            vertex(v[i], v[i + 1], v[i + 2], v[i + 3], v[i + 4]);
            vertex(v[i + 12], v[i + 13], v[i + 14], v[i + 15], v[i + 16]);
            vertex(v[i + 6], v[i + 7], v[i + 8], v[i + 9], v[i + 10]);
            vertex(v[i + 12], v[i + 13], v[i + 14], v[i + 15], v[i + 16]);
            vertex(v[i], v[i + 1], v[i + 2], v[i + 3], v[i + 4]);
            vertex(v[i + 18], v[i + 19], v[i + 20], v[i + 21], v[i + 22]);
        }
    }

    void vertex(float x, float y, float color, float u, float v){
        float dx = x - cx, dy = y - cy;
        vertex[0] = center.x + axisX.x * dx + axisY.x * dy;
        vertex[1] = center.y + axisX.y * dx + axisY.y * dy;
        vertex[2] = center.z + axisX.z * dx + axisY.z * dy;
        vertex[3] = color;
        vertex[4] = u;
        vertex[5] = v;
        batch.vertex(vertex);
    }

    @Override
    public void dispose(){
        batch.dispose();
    }
}
