package app.dashboard

import app.dashboard.i18n.L
import app.dashboard.i18n.Lang
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.dashboard.server.DashboardServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 常駐サービス。定期取得と、PC・他端末向けの設定サーバーを生かし続ける。
 * 画面が背面に回っても止めないために前面サービスにしている（種別は specialUse）。
 */
class DashboardService : LifecycleService() {

    override fun onCreate() {
        super.onCreate()

        // startForegroundService() から 5 秒以内に startForeground() を呼ばないとプロセスごと落とされる。
        // 重い初期化より必ず先に置く（実機で実際に落ちた）。
        runCatching { startForegroundCompat() }
            .onFailure { Log.e(TAG, "startForeground に失敗", it) }

        lifecycleScope.launch(Dispatchers.IO) {
            val graph = AppGraph.get(applicationContext)
            runCatching { graph.server.start() }
                .onFailure { Log.e(TAG, "サーバーの起動に失敗", it) }

            // 曲は数分で変わるので、他より短い間隔で見に行く
            launch {
                while (isActive) {
                    step("Spotify の定期取得でエラー") { graph.spotify.refreshIfDue() }
                    delay(SPOTIFY_TICK_MS)
                }
            }

            // 各取得先が自分の間隔を持っているので、ここは声をかけるだけ。1 つの失敗で他を止めない。
            var shownLang = Lang.current
            while (isActive) {
                // 表示の言語を変えたら、常駐の通知も出し直す
                if (Lang.current != shownLang) {
                    shownLang = Lang.current
                    runCatching { startForegroundCompat() }
                }
                step("設定の自動バックアップでエラー") { graph.backups.autoIfDue() }
                step("プリセットの時刻での切り替えでエラー") { graph.presets.tickSchedule() }
                step("プライバシーモードの自動でエラー") { graph.privacy.tick(graph.config.get().display.privacyAuto) }
                step("天気の定期取得でエラー") { graph.weather.refreshIfDue() }
                step("防災情報の定期取得でエラー") { graph.disaster.refreshIfDue() }
                step("フィードの定期取得でエラー") { graph.feed.refreshIfDue() }
                step("メモの定期取得でエラー") { graph.memo.refreshIfDue() }
                step("運行情報の定期取得でエラー") { graph.train.refreshIfDue() }
                step("予定の定期取得でエラー") { graph.calendar.refreshIfDue() }
                // アカウントの要らない取得先は、カードを出しているときだけ通信する
                val d = graph.config.get().display
                val cd = graph.config.get().countdown.builtins
                step("今日は何の日の定期取得でエラー") { graph.today.refreshIfDue(d.showToday) }
                step("株価の定期取得でエラー") { graph.stocks.refreshIfDue(d.showStocks) }
                step("暗号通貨の定期取得でエラー") { graph.crypto.refreshIfDue(d.showCrypto) }
                step("写真の定期取得でエラー") { graph.photos.refreshIfDue(d.showPhotos) }
                step("GitHub の定期取得でエラー") { graph.github.refreshIfDue(d.showGithub) }
                step("スマートホームの定期取得でエラー") { graph.home.refreshIfDue(d.showHome) }
                step("空気・体調の定期取得でエラー") { graph.healthRepo.refreshIfDue(d.showHealth) }
                step("自作カードの定期取得でエラー") { graph.widgets.refreshIfDue(d) }
                step("祝日の定期取得でエラー") { graph.holidays.refreshIfDue(d.showCountdown && ("holiday" in cd || "dayoff" in cd)) }
                delay(TICK_MS)
            }
        }
    }

    /** 1 つの取得の失敗で他を止めない。ただしサービスの終了（キャンセル）は失敗として数えず、そのまま止める。 */
    private inline fun step(message: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, message, e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { AppGraph.get(applicationContext).server.stop() }
        // 自作カードの値と履歴は数秒おきにまとめて書くので、止まる前に書き切る
        runCatching { AppGraph.get(applicationContext).widgets.save() }
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                L("ダッシュボード稼働中", "Dashboard running"),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                description = L("壁掛けダッシュボードの常時稼働を示す通知です", "Shows that the wall dashboard is running")
            }
            manager.createNotificationChannel(channel)
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(L("Dashboard 稼働中", "Dashboard is running"))
            .setContentText(L("設定: http://127.0.0.1:${DashboardServer.PORT}/settings", "Settings: http://127.0.0.1:${DashboardServer.PORT}/settings"))
            .setSmallIcon(R.drawable.ic_stat_dashboard)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "DashboardService"
        private const val CHANNEL_ID = "dashboard_running"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_MS = 15_000L
        private const val SPOTIFY_TICK_MS = 5_000L

        fun start(context: Context) {
            val intent = Intent(context, DashboardService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { Log.e(TAG, "サービス起動に失敗", it) }
        }
    }
}
