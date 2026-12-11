package com.yamada.embypocket;

/** Android-free TV dialog bounds and row/column focus rules, also exercised on the host. */
final class KeepAliveTvLayout {
    static final int LEFT = 0, RIGHT = 1, UP = 2, DOWN = 3;

    private KeepAliveTvLayout() {}

    /** Rows contain only enabled, visible controls. A direction never escapes the dialog. */
    static int target(int[][] rows, int from, int direction) {
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < rows[row].length; column++) {
                if (rows[row][column] != from) continue;
                if (direction == LEFT) return rows[row][Math.max(0, column - 1)];
                if (direction == RIGHT) return rows[row][Math.min(rows[row].length - 1, column + 1)];
                int step = direction == UP ? -1 : direction == DOWN ? 1 : 0;
                if (step == 0) return from;
                int other = row + step;
                while (other >= 0 && other < rows.length && rows[other].length == 0) other += step;
                if (other < 0 || other >= rows.length) return from;
                // Select the closest column centre in the adjacent visible row. Integer
                // distances keep ties stable (left first), even between 2- and 3-way rows.
                int nearest = 0, distance = Integer.MAX_VALUE;
                for (int candidate = 0; candidate < rows[other].length; candidate++) {
                    int delta = Math.abs((2 * candidate + 1) * rows[row].length
                            - (2 * column + 1) * rows[other].length);
                    if (delta < distance) { distance = delta; nearest = candidate; }
                }
                return rows[other][nearest];
            }
        }
        return from;
    }

    /** Pixel dimensions leave TV overscan space on all sides, including high-density 720p. */
    static int[] bounds(int width, int height, float density, boolean picker) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        if (!(density > 0) || Float.isInfinite(density)) density = 1f;
        int horizontal = Math.min(Math.round(32 * density), width / 8);
        int vertical = Math.min(Math.round(24 * density), height / 8);
        return new int[]{Math.max(1, Math.min(Math.round((picker ? 680 : 760) * density), width - 2 * horizontal)),
                Math.max(1, Math.min(Math.round((picker ? 600 : 720) * density), height - 2 * vertical))};
    }
}
