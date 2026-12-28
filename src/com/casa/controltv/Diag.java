package com.casa.controltv;

import java.util.ArrayDeque;

/** Últimos sucesos de la conexión, para el informe de diagnóstico. Nunca guarda texto escrito ni audio. */
final class Diag {
    private static final int MAX = 120;
    private static final long START = System.nanoTime();
    private static final ArrayDeque<String> lines = new ArrayDeque<String>();

    static synchronized void add(String s) {
        if (lines.size() == MAX) lines.remove();
        lines.add((System.nanoTime() - START) / 1000000 + " ms  " + s);
    }

    static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String s : lines) sb.append(s).append('\n');
        return sb.toString();
    }

    private Diag() { }
}
