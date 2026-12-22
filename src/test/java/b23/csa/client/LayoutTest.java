package b23.csa.client;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

public final class LayoutTest {
    private LayoutTest() {}
    public static void main(String[] args) throws Exception {
        for (int width : List.of(92, 140, 286, 398)) {
            var row = Layout.sliderRow(12, 20, width);
            var label = row.label();
            var track = row.track();
            check(label.right() + 5 <= track.x(), "Slider handle travel must not cross the label");
            check(track.width() >= 32 && track.right() == 12 + width, "Slider has usable travel and fits the row");
        }
        for (int scale : List.of(80, 100, 120)) {
            int titleBottom = Layout.settingsTitleY(8) + (9 * scale + 99) / 100;
            var first = Layout.settingsAction(84, 8, 224, 0);
            check(first.y() >= titleBottom + 4, "Settings title needs a gap above the first button");
            var buttons = List.of(first, Layout.settingsAction(84, 8, 224, 1), Layout.settingsAction(84, 8, 224, 2),
                    Layout.settingsAction(84, 8, 224, 3));
            disjoint(buttons);
            check(buttons.getLast().bottom() < 126, "Settings actions remain above the narrow footer");
        }
        for (int width : List.of(240, 320, 640, 1280)) {
            for (int height : List.of(150, 170, 240, 480)) categoryToolbar(width, height);
        }
        System.out.println("PASS: category toolbar shares one right column at 16 window sizes");
        for (int height : List.of(150, 170, 240, 480)) {
            var frame = Layout.frame(320, height);
            int sidebar = Math.clamp(frame.width() / 5, 70, 104);
            int x = frame.left() + sidebar + 6;
            int bodyWidth = frame.width() - sidebar - 12;
            int footer = frame.top() + frame.height() - 28;
            int categoryY = frame.top() + (Layout.compact(frame.height()) ? 50 : 59);
            var categoryActions = Layout.categoryActions(x, categoryY, bodyWidth, 3);
            check(categoryActions.size() == 3 && categoryActions.get(1).x() > categoryActions.get(0).right(), "delete category sits beside create");
            disjoint(categoryActions);
            for (var action : categoryActions) check(action.right() <= x + bodyWidth && action.width() >= 50, "category actions inside narrow body");
            var order = Layout.orderLayout(x, frame.top(), bodyWidth, footer);
            var toolbar = invoke("stockBrowser", new Class<?>[]{int.class, int.class, int.class},
                    x, frame.top(), order.stockWidth());
            var search = (Layout.Rect)toolbar.getClass().getDeclaredMethod("search").invoke(toolbar);
            var sort = (Layout.Rect)toolbar.getClass().getDeclaredMethod("sort").invoke(toolbar);
            check(search.width() >= 24 && sort.width() >= 24, "narrow toolbar remains usable");
            var mixed = (Layout.Rect)invoke("mixedControl", new Class<?>[]{int.class, int.class, int.class, int.class},
                    frame.left(), frame.top(), sidebar, footer);
            disjoint(List.of(mixed, new Layout.Rect(frame.left() + 6, footer, sidebar - 12, 20),
                    new Layout.Rect(frame.left() + 6, frame.top() + 12, sidebar - 12,
                            (Layout.compact(frame.height()) ? 20 : 26) * 2 + (Layout.compact(frame.height()) ? 16 : 20))));
            check(mixed.y() >= frame.top() && mixed.bottom() <= footer, "mixed button stays above close");
            var controls = Layout.stockControls(x, frame.top(), order.stockWidth());
            var gridTopStock = frame.top() + Layout.STOCK_ROWS_Y;
            var stockGrid = Layout.stockGrid(order.stockWidth(), footer - gridTopStock - 2);
            check(stockGrid.rows() >= 1, "320x" + height + " must show a stock row");
            disjoint(List.of(search, sort, controls.previous(), controls.name(), controls.next(), controls.create(),
                    controls.intake(), controls.input(), controls.scan(), controls.sort(), controls.output(),
                    new Layout.Rect(x, gridTopStock, order.stockWidth(), stockGrid.rows() * stockGrid.cellHeight()),
                    new Layout.Rect(x, footer, order.stockWidth(), 20),
                    new Layout.Rect(order.orderX() - 1, frame.top() + 5, order.orderWidth() + 2, footer - frame.top() + 17)));
            int inner = frame.width() - 24;
            int left = frame.left() + 12;
            int categoryFooter = frame.top() + frame.height() - 26;
            var picker = Layout.categoryCards(left, frame.top() + 58, inner, categoryFooter);
            check(picker.pageSize() > 0, "narrow deletion picker has a visible category");
            var pickerRects = new ArrayList<>(Layout.categoryActions(left, categoryFooter, inner, 3));
            for (int i = 0; i < picker.pageSize(); i++) pickerRects.add(picker.tile(i));
            disjoint(pickerRects);
            var rules = invoke("categoryRules", new Class<?>[]{int.class, int.class, int.class, int.class},
                    left, frame.top(), inner, categoryFooter);
            var rects = new ArrayList<Layout.Rect>();
            @SuppressWarnings("unchecked")
            var actions = (List<Layout.Rect>)rules.getClass().getDeclaredMethod("actions").invoke(rules);
            rects.addAll(actions);
            for (String name : List.of("remove", "confirm", "cancel"))
                rects.add((Layout.Rect)rules.getClass().getDeclaredMethod(name).invoke(rules));
            int grid = (int)rules.getClass().getDeclaredMethod("gridTop").invoke(rules);
            int rows = (int)rules.getClass().getDeclaredMethod("rows").invoke(rules);
            check(rows >= 1, "320x" + height + " must show at least one real rule row");
            rects.add(new Layout.Rect(left, grid, inner, rows * 22));
            rects.add(new Layout.Rect(left, categoryFooter, inner, 20));
            disjoint(rects);
            for (var rect : rects) check(rect.x() >= frame.left() && rect.right() <= frame.left() + frame.width()
                    && rect.y() >= frame.top() && rect.bottom() <= frame.top() + frame.height(), "inside category frame");
        }
        System.out.println("LayoutTest PASS: 320x150/170/240/480 toolbar/rule actions/grid/footer disjoint; at least one rule row");
    }

    private static void categoryToolbar(int width, int height) {
        var frame = Layout.frame(width, height);
        int sidebar = Math.clamp(frame.width() / 5, 70, 104);
        int x = frame.left() + sidebar + 6;
        int body = frame.width() - sidebar - 12;
        var toolbar = Layout.categoryToolbar(x, frame.top(), body, frame.height());
        var create = toolbar.newWarehouse();
        var remove = toolbar.deleteWarehouse();
        check(create.x() == remove.x() && create.right() == remove.right(), "warehouse buttons share both column edges");
        check(create.right() == x + body && create.bottom() < remove.y(), "right column stays in order");
        var all = List.of(toolbar.previous(), toolbar.next(), create, toolbar.newCategory(), toolbar.deleteCategory(), remove);
        disjoint(all);
        for (var a : all) check(a.x() >= x && a.right() <= x + body && a.width() >= 20, "category controls fit body");
        check(remove.bottom() <= frame.top() + Layout.dashboardFirstRow(frame.height(), true), "toolbar remains above categories");
    }

    private static Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
        try { return Layout.class.getDeclaredMethod(name, types).invoke(null, args); }
        catch (NoSuchMethodException missing) { throw new AssertionError("responsive search/removal layout is missing", missing); }
        catch (InvocationTargetException failure) { throw new AssertionError(failure.getCause()); }
    }
    private static void disjoint(List<Layout.Rect> rects) {
        for (int i = 0; i < rects.size(); i++) for (int j = i + 1; j < rects.size(); j++) {
            var a = rects.get(i); var b = rects.get(j);
            check(a.right() <= b.x() || b.right() <= a.x() || a.bottom() <= b.y() || b.bottom() <= a.y(),
                    "overlap: " + a + " / " + b);
        }
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
