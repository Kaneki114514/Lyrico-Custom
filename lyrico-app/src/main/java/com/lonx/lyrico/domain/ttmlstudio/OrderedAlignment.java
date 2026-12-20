package com.lonx.lyrico.domain.ttmlstudio;

import java.util.Arrays;

/**
 * Maximum-score monotone sequence alignment. Scores use a rolling window. Only
 * traceback directions live for the full grid. No per-cell objects or boxed scores.
 */
final class OrderedAlignment {
    interface Scorer {
        void candidates(int target, int source, OrderedAlignment grid);
    }
    interface Match {
        void accept(int target, int source, int targetCount, int sourceCount);
    }

    private static final int SKIP_SOURCE = 1;
    private static final int SKIP_TARGET = 50;
    private final int height, width, window;
    private final int[][] scores;
    private final byte[] first, last;
    private int row, column, best, low, high;

    private OrderedAlignment(int n, int m, int span, boolean comparePaths) {
        if (n < 0 || m < 0 || span < 1 || span > 4 || (long)n * m > 6000000L)
            throw new IllegalArgumentException("Invalid alignment bounds");
        height = n;
        width = m;
        window = span + 1;
        scores = new int[window][m + 1];
        first = new byte[n * m];
        last = comparePaths ? new byte[n * m] : null;
    }

    static OrderedAlignment blocks(int n, int m, Scorer scorer) {
        OrderedAlignment result = new OrderedAlignment(n, m, 4, true);
        result.fill(scorer);
        return result;
    }

    private void fill(Scorer scorer) {
        for (row = height - 1; row >= 0; row--) {
            int[] current = scores[row % window];
            int[] next = scores[(row + 1) % window];
            for (column = width - 1; column >= 0; column--) {
                int down = next[column], right = current[column + 1];
                best = Math.max(down, right);
                low = right >= down ? SKIP_SOURCE : SKIP_TARGET;
                high = down >= right ? SKIP_TARGET : SKIP_SOURCE;
                scorer.candidates(row, column, this);
                current[column] = best;
                int pos = row * width + column;
                first[pos] = (byte)low;
                if (last != null) last[pos] = (byte)high;
            }
        }
    }

    void offer(int targets, int sources, int score) {
        int total = score + scores[(row + targets) % window][column + sources];
        int step = 10 * targets + sources;
        if (total > best) {
            best = total;
            low = high = step;
        } else if (total == best) {
            low = Math.min(low, step);
            high = Math.max(high, step);
        }
    }

    void trace(boolean latest, Match match) {
        byte[] path = latest ? last : first;
        int i = 0, j = 0;
        while (i < height && j < width) {
            int step = path[i * width + j];
            if (step == SKIP_SOURCE) j++;
            else if (step == SKIP_TARGET) i++;
            else {
                int targets = step / 10, sources = step % 10;
                match.accept(i, j, targets, sources);
                i += targets;
                j += sources;
            }
        }
    }

    /** Preserve original LCS tie rules: identical units first, then skip target. */
    static int[] characters(String target, String source) {
        OrderedAlignment grid = new OrderedAlignment(target.length(), source.length(), 1, false);
        grid.fill((i, j, cell) -> {
            if (target.charAt(i) == source.charAt(j)) {
                cell.best = 1 + cell.scores[(i + 1) % cell.window][j + 1];
                cell.low = 11;
            } else cell.low = cell.high;
        });
        if (grid.scores[0][0] * 2 < Math.max(target.length(), source.length())) return null;
        int[] result = new int[target.length()];
        Arrays.fill(result, -1);
        grid.trace(false, (i, j, u, v) -> result[i] = j);
        return result;
    }
}
