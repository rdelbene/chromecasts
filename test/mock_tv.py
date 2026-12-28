"""Chromecast simulado, con los mensajes protobuf de la librería androidtvremote2."""
import importlib.util, hashlib, os, socket, ssl, subprocess, sys, threading, time
from cryptography import x509
REF = sys.argv[1]; CERT_DIR = sys.argv[2]
def load(n):
    s = importlib.util.spec_from_file_location(n, f'{REF}/{n}.py'); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m
polo, rm = load('polo_pb2'), load('remotemessage_pb2')
subprocess.run(['openssl','req','-x509','-newkey','rsa:2048','-nodes','-keyout','srv.key','-out','srv.crt','-days','30','-subj','/CN=atvremote-mock'],check=True,capture_output=True,cwd=CERT_DIR)
S = lambda f: os.path.join(CERT_DIR, f)
def ctx(trust):
    c = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); c.load_cert_chain(S('srv.crt'), S('srv.key')); c.verify_mode = ssl.CERT_REQUIRED
    if trust: c.load_verify_locations(S('client.pem'))
    return c
def recv(c, cls):
    n = sh = 0
    while True:
        b = c.recv(1)
        if not b: raise EOFError
        n |= (b[0] & 127) << sh; sh += 7
        if b[0] < 128: break
    d = b''
    while len(d) < n:
        x = c.recv(n - len(d))
        if not x: raise EOFError
        d += x
    m = cls(); m.ParseFromString(d); return m
def send(c, m):
    d = m.SerializeToString(); n = len(d); h = b''
    while n > 127: h += bytes([n & 127 | 128]); n >>= 7
    c.sendall(h + bytes([n]) + d)
def nums(der):
    p = x509.load_der_x509_certificate(der).public_key().public_numbers(); b = lambda v: v.to_bytes((v.bit_length() + 7) // 8, 'big')
    return b(p.n) + b(p.e)
def out(*a): print(*a, flush=True)
def pair(c):
    def msg(): m = polo.OuterMessage(); m.protocol_version = 2; m.status = 200; return m
    r = recv(c, polo.OuterMessage); assert r.pairing_request.service_name == 'atvremote'; out('PAIR', r.pairing_request.client_name)
    m = msg(); m.pairing_request_ack.server_name = 'x'; send(c, m)
    r = recv(c, polo.OuterMessage); assert r.options.preferred_role == 1 and r.options.input_encodings[0].type == 3
    m = msg(); m.options.preferred_role = 2; send(c, m)
    r = recv(c, polo.OuterMessage); assert r.configuration.client_role == 1 and r.configuration.encoding.symbol_length == 6
    m = msg(); m.configuration_ack.SetInParent(); send(c, m)
    srv = ssl.PEM_cert_to_DER_cert(open(S('srv.crt')).read()); nonce = os.urandom(2)
    h = hashlib.sha256(nums(c.getpeercert(True)) + nums(srv) + nonce).digest()
    out('CODE', (h[:1] + nonce).hex().upper())
    r = recv(c, polo.OuterMessage); assert r.secret.secret == h
    m = msg(); m.secret_ack.secret = h; send(c, m); out('PAIRED')
conns = 0
def remote(c):
    global conns; conns += 1; k = conns
    M = rm.RemoteMessage
    m = M(); m.remote_configure.code1 = 639; m.remote_configure.device_info.model = 'Chromecast'; send(c, m)
    r = recv(c, M); assert r.remote_configure.device_info.package_name == 'atvremote'; out('FEATURES', r.remote_configure.code1)
    m = M(); m.remote_set_active.active = 639; send(c, m); r = recv(c, M); assert r.HasField('remote_set_active')
    m = M(); m.remote_ime_key_inject.app_info.counter = 7; m.remote_ime_key_inject.text_field_status.counter_field = 9; send(c, m)
    m = M(); m.remote_set_volume_level.volume_max = 100; m.remote_set_volume_level.volume_level = 42; send(c, m)
    m = M(); m.remote_ping_request.val1 = 300; send(c, m); r = recv(c, M); assert r.remote_ping_response.val1 == 300
    m = M(); m.remote_start.started = True; send(c, m); n = 0
    while True:
        r = recv(c, M); f = r.ListFields()[0][0].name
        if f == 'remote_key_inject':
            out('KEY', r.remote_key_inject.key_code, r.remote_key_inject.direction); n += 1
            if r.remote_key_inject.key_code == 84: m = M(); m.remote_voice_begin.session_id = 5; send(c, m)
            if r.remote_key_inject.key_code == 3 and k == 1: out('CUT'); c.close(); return
        elif f == 'remote_voice_payload': out('AUDIO', r.remote_voice_payload.session_id, len(r.remote_voice_payload.samples))
        else:
            if f == 'remote_voice_end': m = M(); m.remote_voice_end.session_id = 5; send(c, m)
            out(f, str(getattr(r, f)).replace('\n', ' '))
def serve(port, trust, fn):
    s = socket.create_server(('127.0.0.1', port)); 
    def one(c):
        try: fn(ctx(trust()).wrap_socket(c, server_side=True))
        except ssl.SSLError as e: out('TLS-REJECT')
        except (EOFError, ConnectionError, OSError): out('CLOSED')
    while True: c, _ = s.accept(); threading.Thread(target=one, args=(c,), daemon=True).start()
threading.Thread(target=serve, args=(16467, lambda: True, pair), daemon=True).start()
threading.Thread(target=serve, args=(16466, lambda: os.path.exists(S('paired')), remote), daemon=True).start()
out('UP'); time.sleep(60)
