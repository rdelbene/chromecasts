package android.bluetooth;

import java.util.List;
import java.util.concurrent.Executor;

/** Solo para compilar contra Android 6: en el teléfono se usa la clase real (Android 9+). No va en el APK. */
public final class BluetoothHidDevice implements BluetoothProfile {
    public abstract static class Callback {
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) { }
        public void onConnectionStateChanged(BluetoothDevice device, int state) { }
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) { }
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) { }
    }

    private BluetoothHidDevice() { }

    public boolean registerApp(BluetoothHidDeviceAppSdpSettings sdp, BluetoothHidDeviceAppQosSettings inQos,
            BluetoothHidDeviceAppQosSettings outQos, Executor executor, Callback callback) { return false; }
    public boolean unregisterApp() { return false; }
    public boolean sendReport(BluetoothDevice device, int id, byte[] data) { return false; }
    public boolean replyReport(BluetoothDevice device, byte type, byte id, byte[] data) { return false; }
    public boolean reportError(BluetoothDevice device, byte error) { return false; }
    public boolean connect(BluetoothDevice device) { return false; }
    public boolean disconnect(BluetoothDevice device) { return false; }
    @Override public int getConnectionState(BluetoothDevice device) { return 0; }
    @Override public List<BluetoothDevice> getConnectedDevices() { return null; }
    @Override public List<BluetoothDevice> getDevicesMatchingConnectionStates(int[] states) { return null; }
}
