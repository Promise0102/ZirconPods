package local.roselink.lite

import android.content.*
import android.os.IBinder

internal class PhoneEqClient(context: Context, private val listener: (PhoneEqState) -> Unit) {
    private val context = context.applicationContext
    private var service: PhoneEqEngine? = null
    private var closed = false
    private val pending = linkedMapOf<Int, String>()
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (closed) return
            service = (binder as EarphoneService.LocalBinder).service().phoneEq()
            service!!.addListener(listener)
            pending.forEach { (id, owner) -> service!!.offerSession(id, owner) }; pending.clear()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            if (!closed) listener(PhoneEqState().apply { status = "手机 EQ 服务已停止，请重新启用" })
        }
    }
    private val bound = this.context.bindService(Intent(this.context, EarphoneService::class.java), connection, Context.BIND_AUTO_CREATE)
    fun enable(gains: IntArray, global: Boolean) {
        if (closed) return
        try { context.startForegroundService(Intent(context, EarphoneService::class.java).setAction(PhoneEqEngine.ENABLE)
            .putExtra(PhoneEqEngine.GAINS, gains.clone()).putExtra(PhoneEqEngine.GLOBAL, global)) }
        catch (error: Exception) { listener(PhoneEqState().apply { status = "启动手机EQ失败：${error.message}" }) }
    }
    fun disable() { service?.disable() }
    fun previewMix(levels: IntArray) { service?.previewMix(levels) }
    fun selectSound(preset: Int, levels: IntArray? = null) { service?.selectSound(preset, levels) }
    fun startSound(route: Int, preset: Int, uri: android.net.Uri? = null,
                   grant: Intent? = null, session: Int = 0, owner: String = "") {
        if (closed) return
        val intent = Intent(context, EarphoneService::class.java).setAction(SoundEngine.START)
            .putExtra(SoundEngine.ROUTE, route).putExtra(SoundEngine.PRESET, preset)
            .putExtra(SoundEngine.SESSION, session).putExtra(SoundEngine.OWNER, owner)
        if (uri != null) intent.setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (grant != null) intent.putExtra(SoundEngine.GRANT, grant)
        try { context.startForegroundService(intent) }
        catch (error: Exception) {
            listener((service?.snapshot() ?: PhoneEqState()).apply { soundStatus = "无法启动音效，请从前台重试" })
        }
    }
    fun retry() { service?.retry() }
    fun offerSession(id: Int, owner: String) {
        if (closed || id <= 0) return
        if (service != null) service!!.offerSession(id, owner)
        else if (pending.size < 16) pending[id] = owner.take(120)
    }
    fun close() {
        closed = true; service?.removeListener(listener); service = null; pending.clear()
        if (bound) context.unbindService(connection)
    }
}
