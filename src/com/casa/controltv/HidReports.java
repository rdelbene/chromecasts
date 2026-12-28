package com.casa.controltv;

/** Lo que el teléfono le dice al Chromecast por Bluetooth: un teclado más teclas de control remoto. */
final class HidReports {
    static final int KEYBOARD = 1, CONSUMER = 2;

    static final byte[] DESCRIPTOR = Identity.hex(
            // teclado: modificadores, reservado y 6 teclas (8 bytes)
            "05010906a1018501050719e029e71500250175019508810295017508810195067508150025650507190029658100c0"
            // control remoto: un código de 16 bits
            + "050c0901a1018502150026ff0319002aff03751095018100c0");

    /** Primer byte: número de informe. El resto: datos con la tecla apretada. Null si la tecla no existe. */
    static byte[] pressed(int androidKey) {
        switch (androidKey) {
            case 19: return keyboard(0x52); // arriba
            case 20: return keyboard(0x51); // abajo
            case 21: return keyboard(0x50); // izquierda
            case 22: return keyboard(0x4F); // derecha
            case 23: return keyboard(0x28); // OK (Enter)
            case 4: return consumer(0x224); // volver
            case 3: return consumer(0x223); // inicio
            case 26: return consumer(0x30); // encendido
            default: return null;
        }
    }

    /** Tamaño de los datos de un informe, sin contar su número. */
    static int size(int report) {
        return report == KEYBOARD ? 8 : 2;
    }

    private static byte[] keyboard(int usage) {
        return new byte[]{KEYBOARD, 0, 0, (byte) usage, 0, 0, 0, 0, 0};
    }

    private static byte[] consumer(int usage) {
        return new byte[]{CONSUMER, (byte) usage, (byte) (usage >> 8)};
    }

    private HidReports() { }
}
