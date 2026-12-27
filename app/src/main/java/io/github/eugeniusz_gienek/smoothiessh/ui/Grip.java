package io.github.eugeniusz_gienek.smoothiessh.ui;

import android.graphics.Paint;
import android.util.Log;
import io.github.eugeniusz_gienek.smoothiessh.Written;
import java.lang.reflect.Field;
import org.connectbot.terminal.SelectionController;
import org.connectbot.terminal.SelectionManager;
import org.connectbot.terminal.SelectionMode;
import org.connectbot.terminal.SelectionRange;
import org.connectbot.terminal.TerminalLine;
import org.connectbot.terminal.TerminalScreenState;
import org.connectbot.terminal.TerminalSnapshot;
import org.connectbot.terminal.TerminalTextPaint;

/**
 * What the terminal knows about its text and what's selected in it. Its library only tells itself, so Kotlin wouldn't let
 * anybody else ask. In Java, one can. If another version of the library is different, this doesn't compile any more or
 * finds nothing, and then the usual way to select something is still there.
 */
final class Grip implements Written {
    private final SelectionManager selection;
    private final TerminalScreenState screen;
    private final TerminalTextPaint paint;

    private Grip(SelectionManager selection, TerminalScreenState screen, TerminalTextPaint paint) {
        this.selection = selection;
        this.screen = screen;
        this.paint = paint;
    }

    /** Returns null if the library isn't as it was */
    static Grip of(SelectionController controller) {
        SelectionManager selection = null;
        TerminalScreenState screen = null;
        TerminalTextPaint paint = null;
        try {
            for (Field field : controller.getClass().getDeclaredFields()) {
                field.setAccessible(true);
                Object value = field.get(controller);
                if (value instanceof SelectionManager) selection = (SelectionManager) value;
                if (value instanceof TerminalScreenState) screen = (TerminalScreenState) value;
                if (value instanceof TerminalTextPaint) paint = (TerminalTextPaint) value;
            }
        } catch (Exception e) {
            Log.w("SmoothieSSH", "The terminal is different", e);
        }
        if (selection == null || screen == null || paint == null) return null;
        return new Grip(selection, screen, paint);
    }

    private TerminalSnapshot now() {
        return screen.getSnapshot();
    }

    private TerminalLine line(int row) {
        return now().getLine(row);
    }

    float cellWidth() {
        return paint.measureText("M");
    }

    float cellHeight() {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        return Math.max(1f, (float) Math.ceil(metrics.descent - metrics.ascent));
    }

    /** All of them, with those that aren't on the screen any more */
    @Override
    public int getRows() {
        return now().getScrollback().size() + now().getRows();
    }

    int shown() {
        return now().getRows();
    }

    int columns() {
        return now().getCols();
    }

    /** The row at the top of the screen */
    int top() {
        return now().getScrollback().size() - screen.getScrollbackPosition();
    }

    /** Where the next letter is going to be written */
    int cursor() {
        return now().getScrollback().size() + now().getCursorRow();
    }

    /** Back in time, or forward if it's less than 0 */
    void scroll(int rows) {
        screen.scrollBy(rows);
    }

    @Override
    public String text(int row) {
        return line(row).getCells().columnText();
    }

    @Override
    public boolean wrapped(int row) {
        return line(row).getSoftWrapped();
    }

    @Override
    public boolean half(int row, int column) {
        TerminalLine line = line(row);
        return column > 0 && column < line.getCells().size() && line.getCells().width(column) == 0;
    }

    /** From row, column to row, column, in the order they were written, or null */
    int[] range() {
        SelectionRange range = selection.getSelectionRange();
        if (range == null) return null;
        return new int[] {
            range.getStartPosition().getFirst(), range.getStartPosition().getSecond(), range.getEndPosition().getFirst(), range.getEndPosition().getSecond(),
        };
    }

    /** It never says that it's finished: only then the terminal leaves handles and buttons to others */
    void mark(int row, int column, int toRow, int toColumn) {
        selection.startSelection(row, column, columns(), SelectionMode.CHARACTER.INSTANCE, null, 0);
        selection.updateSelectionEnd(toRow, toColumn);
    }

    boolean busy() {
        return selection.isSelecting();
    }

    void clear() {
        selection.clearSelection();
    }

    String copy() {
        return selection.getSelectedText(now(), 0);
    }
}
