package com.casa.controltv;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Codificador/decodificador mínimo de protobuf: solo lo que usa el protocolo del control. */
final class Pb {
    private static final int MAX_MESSAGE = 4 * 1024 * 1024;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    Pb num(int field, long value) {
        varint(out, ((long) field) << 3);
        varint(out, value);
        return this;
    }

    Pb bytes(int field, byte[] value) {
        varint(out, (((long) field) << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return this;
    }

    Pb str(int field, String value) {
        return bytes(field, utf8(value));
    }

    Pb msg(int field, Pb value) {
        return bytes(field, value.toBytes());
    }

    byte[] toBytes() {
        return out.toByteArray();
    }

    /** Mensaje con el largo adelante, como viaja por la red. */
    byte[] framed() {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        varint(f, out.size());
        byte[] body = out.toByteArray();
        f.write(body, 0, body.length);
        return f.toByteArray();
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7FL) != 0) {
            o.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    static Reader readFramed(InputStream in) throws IOException {
        long len = 0;
        int shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) throw new EOFException("conexión cerrada");
            len |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
            if (shift > 28) throw new IOException("largo inválido");
        }
        if (len > MAX_MESSAGE) throw new IOException("mensaje demasiado grande");
        byte[] buf = new byte[(int) len];
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new EOFException("conexión cerrada");
            off += n;
        }
        return new Reader(buf);
    }

    static final class Reader {
        private static final class Field {
            int number;
            long num;
            byte[] data;
        }

        private final List<Field> fields = new ArrayList<Field>();
        private final byte[] b;
        private int p;

        Reader(byte[] bytes) throws IOException {
            b = bytes;
            while (p < b.length) {
                long tag = varint();
                Field f = new Field();
                f.number = (int) (tag >>> 3);
                switch ((int) (tag & 7)) {
                    case 0:
                        f.num = varint();
                        break;
                    case 1:
                        skip(8);
                        break;
                    case 2:
                        long len = varint();
                        if (len < 0 || len > b.length - p) throw new IOException("campo cortado");
                        f.data = new byte[(int) len];
                        System.arraycopy(b, p, f.data, 0, (int) len);
                        p += (int) len;
                        break;
                    case 5:
                        skip(4);
                        break;
                    default:
                        throw new IOException("tipo de campo desconocido");
                }
                fields.add(f);
            }
        }

        private void skip(int n) throws IOException {
            if (n > b.length - p) throw new IOException("campo cortado");
            p += n;
        }

        private long varint() throws IOException {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (p >= b.length) throw new IOException("número cortado");
                int x = b[p++];
                v |= ((long) (x & 0x7F)) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IOException("número inválido");
        }

        private Field find(int number) {
            for (Field f : fields) if (f.number == number) return f;
            return null;
        }

        boolean has(int number) {
            return find(number) != null;
        }

        int num(int number) {
            Field f = find(number);
            return f == null ? 0 : (int) f.num;
        }

        /** Submensaje; vacío si no está. */
        Reader msg(int number) throws IOException {
            Field f = find(number);
            return new Reader(f == null || f.data == null ? new byte[0] : f.data);
        }
    }
}
