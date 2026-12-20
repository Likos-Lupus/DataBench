import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

class GenerateIcons {

    private static final Path ROOT = Path.of(
            "modules/common/src/main/resources/assets/databench/textures/gui/icons");
    private static final int SIZE = 16;
    private static final int INK = 0xFFCED0D6;
    private static final int SURFACE = 0xFF43454A;
    private static final int BLUE = 0xFF548AF7;
    private static final int GREEN = 0xFF67B36B;
    private static final int YELLOW = 0xFFF2C55C;
    private static final int RED = 0xFFFF6B76;
    private static final int PURPLE = 0xFFB589EC;
    private static final int WHITE = 0xFFFFFFFF;
    private static final Map<String, BufferedImage> icons = new LinkedHashMap<>();

    public static void main(String[] args) throws IOException {
        Files.createDirectories(ROOT.resolve("stripe"));
        files();
        actions();
        controls();
        messages();
        windows();
        for (var entry : icons.entrySet()) {
            var image = entry.getValue();
            for (int i = 0; i < SIZE; i++) {
                if ((
                        image.getRGB(i, 0) | image.getRGB(i, 15) | image.getRGB(0, i)
                                | image.getRGB(15, i)
                ) != 0) {
                    throw new IllegalArgumentException(entry.getKey() + " needs a transparent rim");
                }
            }
            ImageIO.write(image, "png", ROOT.resolve(entry.getKey() + ".png").toFile());
        }
    }

    private static void files() {
        new Icon().box(BLUE, 1, 1, 14, 14).fill(0xFF385CB9, 5, 5)
                .stroke(WHITE, 3, 4, 5, 4, 6, 5, 6, 10, 5, 11, 3, 11, 3, 4)
                .stroke(WHITE, 9, 4, 11, 4, 12, 5, 12, 6, 11, 7, 9, 7, 9, 4)
                .stroke(WHITE, 11, 7, 12, 8, 12, 10, 11, 11, 9, 11, 9, 7).save("workspace");
        folder().fill(SURFACE, 6, 6).save("folder");
        new Icon().line(2, 3, 13, 3)
                .line(2, 6, 9, 6)
                .line(2, 9, 13, 9)
                .line(2, 12, 9, 12)
                .save("file");
        new Icon().stroke(PURPLE, 6, 2, 4, 2, 3, 3, 3, 6, 2, 7, 1, 7)
                .stroke(PURPLE, 2, 7, 3, 8, 3, 12, 4, 13, 6, 13)
                .stroke(PURPLE, 9, 2, 11, 2, 12, 3, 12, 6, 13, 7, 14, 7)
                .stroke(PURPLE, 13, 7, 12, 8, 12, 12, 11, 13, 9, 13).save("json");
        terminal().fill(SURFACE, 2, 4).save("function");
        new Icon().line(5, 5, 2, 8, 5, 11)
                .line(11, 5, 14, 8, 11, 11)
                .stroke(BLUE, 9, 3, 6, 13)
                .save("code");
        folder().fill(SURFACE, 4, 6).box(INK, 4, 7, 7, 10).save("pack");
        new Icon().box(BLUE, 2, 2, 13, 13).fill(0xFF25324D, 3, 3)
                .stroke(BLUE, 6, 4, 7, 4, 7, 5, 6, 5, 6, 4)
                .stroke(BLUE, 8, 6, 9, 6, 9, 7, 8, 7, 8, 6)
                .stroke(BLUE, 6, 8, 7, 8, 7, 9, 6, 9, 6, 8)
                .stroke(BLUE, 8, 10, 9, 10, 9, 11, 8, 11, 8, 10).save("zip");
        new Icon().box(INK, 3, 7, 12, 13)
                .line(5, 7, 5, 4, 6, 3, 9, 3, 10, 4, 10, 7)
                .line(7, 9, 7, 11)
                .save("lock");
        new Icon().stroke(YELLOW, 3, 14, 3, 2, 4, 1, 11, 1, 12, 2, 12, 14, 8, 11, 7, 11, 3, 14)
                .fill(0xFF574820, 6, 5).save("bookmark");
    }

    private static void actions() {
        new Icon().line(2, 7, 12, 7).line(7, 2, 7, 12).save("new");
        new Icon().line(2, 2, 11, 2, 13, 4, 13, 13, 2, 13, 2, 2)
                .line(5, 2, 5, 5, 10, 5, 10, 2).line(4, 13, 4, 9, 11, 9, 11, 13).save("save");
        new Icon().line(4, 5, 4, 13, 5, 14, 11, 14, 12, 13, 12, 5)
                .line(2, 4, 14, 4)
                .line(6, 4, 6, 2, 10, 2, 10, 4)
                .line(7, 7, 7, 11)
                .line(9, 7, 9, 11)
                .save("delete");
        new Icon().line(2, 13, 2, 10, 10, 2, 11, 2, 13, 4, 13, 5, 5, 13, 2, 13)
                .line(8, 4, 11, 7)
                .save("rename");
        new Icon().line(1, 6, 1, 10, 5, 10)
                .line(1, 10, 5, 6, 7, 5, 10, 5, 12, 6, 13, 7, 14, 10)
                .save("revert");
        new Icon().line(3, 8, 3, 6, 4, 4, 6, 2, 9, 2, 11, 3)
                .line(1, 6, 3, 8, 5, 6)
                .line(12, 7, 12, 9, 11, 11, 9, 13, 6, 13, 4, 12)
                .line(10, 9, 12, 7, 14, 9)
                .save("refresh");
        search().save("search");
        new Icon().line(
                        6, 1, 9, 1, 10, 3, 13, 3, 14, 5, 12, 7, 12, 8, 14, 10, 13, 12, 10, 12,
                        9, 14, 6, 14, 5, 12, 2, 12, 1, 10, 3, 8, 3, 7, 1, 5, 2, 3, 5, 3, 6, 1
                )
                .line(7, 5, 8, 5, 10, 7, 10, 8, 8, 10, 7, 10, 5, 8, 5, 7, 7, 5).save("settings");
        play(GREEN).fill(0xFF253627, 6, 7).save("run");
        new Icon().box(INK, 2, 2, 13, 13).line(7, 2, 7, 13).save("split");
        new Icon().line(
                4, 2, 10, 2, 10, 4, 9, 4, 9, 7, 11, 9, 11, 10, 3, 10, 3, 9, 5, 7,
                5, 4, 4, 4, 4, 2
        ).line(7, 10, 7, 13).save("pin");
        new Icon().circle(INK).line(7, 4, 7, 8, 10, 10).save("recent");
    }

    private static void controls() {
        new Icon().line(3, 3, 12, 12).line(12, 3, 3, 12).save("close");
        new Icon().line(3, 8, 6, 11, 13, 4).save("check");
        new Icon().line(4, 6, 8, 10, 12, 6).save("chevron_down");
        new Icon().line(4, 10, 8, 6, 12, 10).save("chevron_up");
        new Icon().line(6, 4, 10, 8, 6, 12).save("chevron_right");
        new Icon().line(2, 7, 13, 7).line(7, 2, 2, 7, 7, 12).save("back");
        new Icon().line(2, 7, 13, 7).line(8, 2, 13, 7, 8, 12).save("forward");
        new Icon().line(4, 2, 8, 6, 12, 2).line(4, 13, 8, 9, 12, 13).save("collapse");
        new Icon().line(4, 6, 8, 2, 12, 6).line(4, 9, 8, 13, 12, 9).save("expand");
        new Icon().dot(INK, 3, 7).dot(INK, 7, 7).dot(INK, 11, 7).save("more");
        new Icon().line(3, 7, 12, 7).save("minimize");
        new Icon().line(2, 4, 13, 4).line(2, 8, 13, 8).line(2, 12, 13, 12).save("menu");
    }

    private static void messages() {
        new Icon().circle(RED).stroke(RED, 5, 5, 10, 10).stroke(RED, 10, 5, 5, 10).save("error");
        new Icon().stroke(YELLOW, 1, 12, 7, 2, 8, 2, 14, 12, 13, 13, 2, 13, 1, 12)
                .fill(0xFF473A21, 8, 8)
                .stroke(YELLOW, 7, 6, 7, 9)
                .dot(YELLOW, 7, 11)
                .save("warning");
        new Icon().circle(BLUE)
                .stroke(BLUE, 6, 7, 7, 7, 7, 11)
                .stroke(BLUE, 6, 11, 9, 11)
                .dot(BLUE, 7, 4)
                .save("info");
        new Icon().circle(GREEN)
                .fill(0xFF253627, 7, 7)
                .stroke(GREEN, 4, 8, 6, 10, 11, 5)
                .save("success");
        new Icon().stroke(YELLOW, 5, 10, 3, 7, 3, 4, 5, 2, 10, 2, 12, 4, 12, 7, 10, 10, 5, 10)
                .fill(0xFF473A21, 7, 6).stroke(YELLOW, 5, 5, 7, 7, 9, 5).stroke(YELLOW, 7, 7, 7, 10)
                .line(5, 12, 10, 12).line(6, 14, 9, 14).save("lightbulb");
    }

    private static void windows() {
        folder().save("project").stripe("project");
        new Icon().circle(INK).line(7, 4, 7, 8).dot(INK, 7, 11).save("problem").stripe("problems");
        new Icon().line(2, 1, 2, 14).line(2, 4, 5, 4).line(2, 11, 5, 11)
                .box(INK, 5, 1, 13, 6).box(INK, 5, 9, 13, 14).save("structure").stripe("structure");
        terminal().save("console").stripe("console");
        new Icon().line(1, 3, 11, 3, 13, 5, 13, 7, 11, 9, 7, 9)
                .line(9, 7, 7, 9, 9, 11).line(1, 8, 4, 8).line(1, 13, 6, 13).save("soft_wrap");
        new Icon().line(2, 2, 7, 2)
                .line(2, 5, 7, 5)
                .line(2, 8, 5, 8)
                .line(11, 2, 11, 10)
                .line(8, 7, 11, 10, 14, 7)
                .line(2, 13, 14, 13)
                .save("scroll_end");
        new Icon().line(2, 11, 3, 10, 3, 6, 4, 4, 6, 3, 9, 3, 11, 4, 12, 6, 12, 10, 13, 11, 2, 11)
                .line(7, 1, 8, 1, 8, 3).line(6, 13, 7, 14, 8, 14, 9, 13).save("bell");
        new Icon().line(2, 3, 6, 3, 9, 6, 9, 8, 13, 8).line(2, 13, 6, 13, 9, 10, 9, 8)
                .stroke(GREEN, 10, 5, 13, 8, 10, 11).save("callers");
        new Icon().line(2, 8, 5, 8, 8, 3, 13, 3)
                .line(5, 8, 8, 12, 13, 12)
                .stroke(BLUE, 11, 1, 13, 3, 11, 5)
                .stroke(BLUE, 11, 10, 13, 12, 11, 14)
                .save("callees");
        new Icon().line(2, 2, 11, 2).line(2, 5, 7, 5).line(2, 8, 5, 8).line(2, 11, 5, 11)
                .stroke(BLUE, 9, 7, 11, 7, 13, 9, 13, 10, 11, 12, 9, 12, 7, 10, 7, 9, 9, 7)
                .stroke(BLUE, 12, 11, 14, 13).save("usages");
        new Icon().line(2, 2, 11, 2, 11, 5).line(2, 2, 2, 13, 11, 13, 11, 11)
                .stroke(GREEN, 6, 8, 14, 8).stroke(GREEN, 9, 5, 6, 8, 9, 11).save("definition");
        new Icon().line(
                2, 6, 5, 6, 5, 4, 6, 3, 8, 3, 9, 4, 9, 6, 12, 6, 12, 9, 13, 9, 14, 10, 14, 11,
                13, 12, 12, 12, 12, 14, 9, 14, 9, 12, 8, 11, 6, 11, 5, 12, 5, 14, 2, 14, 2, 6
        ).save("plugin");
        new Icon().line(1, 4, 7, 1, 8, 1, 14, 4, 14, 11, 8, 14, 7, 14, 1, 11, 1, 4)
                .line(1, 4, 7, 7, 8, 7, 14, 4)
                .line(7, 7, 7, 14)
                .save("datapack")
                .stripe("datapack");
        search().save("search_results").stripe("search_results");
        play(INK).stripe("run");
    }

    private static Icon folder() {
        return new Icon().line(
                2, 2, 6, 2, 8, 4, 13, 4, 14, 5, 14, 12,
                13, 13, 2, 13, 1, 12, 1, 3, 2, 2
        );
    }

    private static Icon terminal() {
        return new Icon().box(INK, 1, 2, 14, 13).line(4, 5, 6, 7, 4, 9).line(8, 10, 11, 10);
    }

    private static Icon search() {
        return new Icon().line(
                5, 2, 8, 2, 10, 3, 11, 5, 11, 8, 10, 10, 8, 11, 5, 11,
                3, 10, 2, 8, 2, 5, 3, 3, 5, 2
        ).line(10, 10, 14, 14);
    }

    private static Icon play(int color) {
        return new Icon().stroke(color, 3, 2, 4, 2, 13, 7, 13, 8, 4, 13, 3, 13, 3, 2);
    }

    private static class Icon {

        private final BufferedImage image = new BufferedImage(
                SIZE,
                SIZE,
                BufferedImage.TYPE_INT_ARGB
        );

        Icon line(int... points) {
            return stroke(INK, points);
        }

        Icon stroke(int color, int... points) {
            for (int i = 2; i < points.length; i += 2) {
                int x = points[i - 2], y = points[i - 1];
                int dx = points[i] - x, dy = points[i + 1] - y;
                int n = Math.max(1, Math.max(Math.abs(dx), Math.abs(dy)));
                for (int step = 0; step <= n; step++) {
                    int px = x + Math.round((float) dx * step / n);
                    int py = y + Math.round((float) dy * step / n);
                    image.setRGB(px, py, color);
                }
            }
            return this;
        }

        Icon box(int color, int x, int y, int right, int bottom) {
            return stroke(
                    color, x + 1, y, right - 1, y, right, y + 1, right, bottom - 1,
                    right - 1, bottom, x + 1, bottom, x, bottom - 1, x, y + 1, x + 1, y
            );
        }

        Icon circle(int color) {
            return stroke(
                    color, 6, 1, 9, 1, 11, 2, 13, 4, 14, 6, 14, 9, 13, 11,
                    11, 13, 9, 14, 6, 14, 4, 13, 2, 11, 1, 9, 1, 6, 2, 4, 4, 2, 6, 1
            );
        }

        Icon fill(int color, int x, int y) {
            if (x < 0 || x >= SIZE || y < 0 || y >= SIZE || image.getRGB(x, y) != 0) {
                return this;
            }
            image.setRGB(x, y, color);
            fill(color, x - 1, y);
            fill(color, x + 1, y);
            fill(color, x, y - 1);
            fill(color, x, y + 1);
            return this;
        }

        void stripe(String id) {
            var mask = new Icon();
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    if (image.getRGB(x, y) == INK) {
                        mask.dot(WHITE, x, y);
                    }
                }
            }
            mask.save("stripe/" + id);
        }

        Icon dot(int color, int x, int y) {
            image.setRGB(x, y, color);
            return this;
        }

        Icon save(String id) {
            if (icons.putIfAbsent(id, image) != null) {
                throw new IllegalArgumentException(id);
            }
            return this;
        }

    }

}
