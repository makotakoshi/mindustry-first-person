package fp;

import arc.*;
import arc.util.*;

import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Mouse capture for mouse-look. Arc has no "lock the cursor" call, so on Windows this uses user32's GetCursorPos,
 * SetCursorPos and ShowCursor through Java's foreign function API (java.lang.foreign, part of the game's bundled Java).
 * It is reached by reflection so the mod still compiles for Java 17. If any of it is unavailable, {@link #available}
 * stays false and the mod falls back to turning while the right mouse button is held.
 */
public class Mouse{
    static boolean available, tried;
    static MethodHandle setPos, getPos, showCursor;
    static Object point;
    static Method getInt;
    static Object intLayout;

    static int anchorX, anchorY;
    static boolean captured, hidden;

    static void init(){
        if(tried) return;
        tried = true;
        if(!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")) return;
        try{
            Class<?> linkerC = Class.forName("java.lang.foreign.Linker");
            Class<?> lookupC = Class.forName("java.lang.foreign.SymbolLookup");
            Class<?> arenaC = Class.forName("java.lang.foreign.Arena");
            Class<?> layoutC = Class.forName("java.lang.foreign.MemoryLayout");
            Class<?> valueC = Class.forName("java.lang.foreign.ValueLayout");
            Class<?> descC = Class.forName("java.lang.foreign.FunctionDescriptor");
            Class<?> segC = Class.forName("java.lang.foreign.MemorySegment");
            Class<?> optC = Class.forName("java.lang.foreign.Linker$Option");
            Class<?> ofIntC = Class.forName("java.lang.foreign.ValueLayout$OfInt");

            Object linker = linkerC.getMethod("nativeLinker").invoke(null);
            Object arena = arenaC.getMethod("global").invoke(null);
            Object user32 = lookupC.getMethod("libraryLookup", String.class, arenaC).invoke(null, "user32", arena);
            Method find = lookupC.getMethod("find", String.class);
            intLayout = valueC.getField("JAVA_INT").get(null);
            Object addr = valueC.getField("ADDRESS").get(null);
            Method of = descC.getMethod("of", layoutC, Array.newInstance(layoutC, 0).getClass());
            Method downcall = linkerC.getMethod("downcallHandle", segC, descC, Array.newInstance(optC, 0).getClass());
            Object noOpts = Array.newInstance(optC, 0);

            Object[] two = (Object[])Array.newInstance(layoutC, 2);
            two[0] = intLayout;
            two[1] = intLayout;
            Object[] one = (Object[])Array.newInstance(layoutC, 1);
            one[0] = addr;
            Object[] oneInt = (Object[])Array.newInstance(layoutC, 1);
            oneInt[0] = intLayout;

            setPos = (MethodHandle)downcall.invoke(linker, ((Optional<?>)find.invoke(user32, "SetCursorPos")).get(), of.invoke(null, intLayout, two), noOpts);
            getPos = (MethodHandle)downcall.invoke(linker, ((Optional<?>)find.invoke(user32, "GetCursorPos")).get(), of.invoke(null, intLayout, one), noOpts);
            showCursor = (MethodHandle)downcall.invoke(linker, ((Optional<?>)find.invoke(user32, "ShowCursor")).get(), of.invoke(null, intLayout, oneInt), noOpts);

            point = arenaC.getMethod("allocate", long.class).invoke(arena, 8L);
            getInt = segC.getMethod("get", ofIntC, long.class);
            available = true;
            Log.info("[First Person] Mouse capture ready");
        }catch(Throwable e){
            Log.warn("[First Person] Mouse capture unavailable (@), hold right mouse to look around", e.toString());
            available = false;
        }
    }

    static int[] pos(){
        try{
            getPos.invokeWithArguments(point);
            return new int[]{(int)getInt.invoke(point, intLayout, 0L), (int)getInt.invoke(point, intLayout, 4L)};
        }catch(Throwable e){
            available = false;
            return null;
        }
    }

    static void set(int x, int y){
        try{
            setPos.invokeWithArguments(x, y);
        }catch(Throwable e){
            available = false;
        }
    }

    static void cursor(boolean show){
        if(hidden == !show) return;
        try{
            //ShowCursor keeps a counter: one call each way keeps it balanced
            showCursor.invokeWithArguments(show ? 1 : 0);
            hidden = !show;
        }catch(Throwable e){
            available = false;
        }
    }

    /** Starts holding the cursor at the centre of the game window. */
    static void capture(){
        init();
        if(!available || captured) return;
        int[] p = pos();
        if(p == null) return;
        //window top-left on screen, from where the cursor is in screen and window coordinates (Arc's y is bottom-up)
        int left = p[0] - Core.input.mouseX(), top = p[1] - (Core.graphics.getHeight() - Core.input.mouseY());
        anchorX = left + Core.graphics.getWidth() / 2;
        anchorY = top + Core.graphics.getHeight() / 2;
        set(anchorX, anchorY);
        cursor(false);
        captured = true;
    }

    static void release(){
        if(!captured) return;
        captured = false;
        cursor(true);
    }

    /** Mouse movement since the last call while captured, then re-centres. {0,0} when not captured. */
    static int[] delta(){
        if(!captured) return new int[]{0, 0};
        int[] p = pos();
        if(p == null){
            release();
            return new int[]{0, 0};
        }
        set(anchorX, anchorY);
        return new int[]{p[0] - anchorX, p[1] - anchorY};
    }
}
