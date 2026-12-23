package com.taksssss.carone

/**
 * 主轨输出路由判据（纯逻辑可自测）。
 * 车机蓝牙在线时优先把主轨钉到蓝牙媒体输出，避免系统在通知/导航/相机切换时把声音送回手机扬声器；
 * 没有蓝牙媒体输出时才跟随系统，最后才回退内置扬声器。
 */
object AudioRouteGate {

    /** 没有可用蓝牙媒体输出。 */
    const val NO_DEVICE = -1

    /** 与 android.media.AudioDeviceInfo 对应的输出类型常量（纯逻辑测试不依赖 Android 类）。 */
    private const val TYPE_BLUETOOTH_A2DP = 8
    private const val TYPE_BLE_HEADSET = 26
    private const val TYPE_BLE_SPEAKER = 27
    private const val TYPE_BLE_BROADCAST = 30

    /** 这一档是否由本应用决定媒体输出。@param mode VendorDetect.MODE_* */
    @JvmStatic
    fun followSystem(mode: Int): Boolean = mode != VendorDetect.MODE_PEER

    /** 是否是可供媒体播放的蓝牙输出。 */
    @JvmStatic
    fun isBluetoothMediaType(type: Int): Boolean =
        type == TYPE_BLUETOOTH_A2DP || type == TYPE_BLE_HEADSET ||
            type == TYPE_BLE_SPEAKER || type == TYPE_BLE_BROADCAST

    /** 蓝牙输出优先级：A2DP 最小，BLE 次之，广播最后。 */
    @JvmStatic
    fun bluetoothPriority(type: Int): Int = when (type) {
        TYPE_BLUETOOTH_A2DP -> 0
        TYPE_BLE_HEADSET, TYPE_BLE_SPEAKER -> 1
        TYPE_BLE_BROADCAST -> 2
        else -> 99
    }

    /**
     * 从已连接的蓝牙媒体输出里选一个目标：优先保留系统当前实际路由，其次上次钉住的车机蓝牙，
     * 再次当前 preference，最后取列表首项。
     */
    @JvmStatic
    fun chooseBluetoothId(
        available: IntArray, routedId: Int, preferredId: Int, lastPinnedId: Int
    ): Int {
        if (available.isEmpty()) {
            return NO_DEVICE
        }
        if (contains(available, routedId)) {
            return routedId
        }
        if (contains(available, lastPinnedId)) {
            return lastPinnedId
        }
        if (contains(available, preferredId)) {
            return preferredId
        }
        return available[0]
    }

    private fun contains(values: IntArray, target: Int): Boolean {
        if (target == NO_DEVICE) {
            return false
        }
        for (value in values) {
            if (value == target) {
                return true
            }
        }
        return false
    }

    /** 蓝牙在线时是否优先钉住蓝牙媒体输出。 */
    @JvmStatic
    fun shouldPreferBluetooth(followSystem: Boolean, bluetoothAvailable: Boolean): Boolean =
        followSystem && bluetoothAvailable

    /**
     * 没有可用蓝牙输出、但系统已经选出路由时，是否清掉 preference 跟随系统。
     */
    @JvmStatic
    fun shouldFollowSystem(
        followSystem: Boolean, bluetoothAvailable: Boolean, systemHasOutput: Boolean
    ): Boolean = followSystem && !bluetoothAvailable && systemHasOutput

    /** 非跟随档或蓝牙/系统都没有输出时，回退钉内置扬声器。 */
    @JvmStatic
    fun shouldPinSpeaker(
        followSystem: Boolean, bluetoothAvailable: Boolean, systemHasOutput: Boolean
    ): Boolean = !followSystem || (!bluetoothAvailable && !systemHasOutput)

    /**
     * 是否再次调用 setPreferredDevice(蓝牙)。
     * 只看 preference 本身：实际路由短暂掉回扬声器时不能清 preference 再重钉，
     * 否则会主动把轨道切回扬声器，触发路由回调风暴和音频积压。
     */
    @JvmStatic
    fun shouldApplyBluetoothPreference(
        force: Boolean, preferredMatches: Boolean
    ): Boolean = force || !preferredMatches

    /** 设备列表变化时是否重评路由：首帧（force=true）必评，否则只在 generation 变化时评。 */
    @JvmStatic
    fun shouldReevaluate(force: Boolean, generationChanged: Boolean): Boolean =
        force || generationChanged
}
