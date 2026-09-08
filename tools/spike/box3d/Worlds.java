import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.JBox3DLoader;

/** How many simulations can exist at once decides whether a chain can have a world of its own. */
public class Worlds {
    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }
        System.out.println("max worlds  : " + B3.GetMaxWorldCount());
        System.out.println("live worlds : " + B3.GetWorldCount());
    }
}
