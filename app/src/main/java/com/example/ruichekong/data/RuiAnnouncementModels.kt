package com.example.ruichekong.data

import androidx.compose.runtime.Immutable

/**
 * 公告弹窗类型：
 * - [MandatoryDisclaimer]：首次进入强制确认（同意后持久化记录版本，后续启动不再弹出；拒绝则退出应用）；
 * - [Notice]：可扩展的系统公告/版本通知位（支持单次确认后静默，不再打扰）。
 */
enum class RuiAnnouncementKind {
    MandatoryDisclaimer,
    Notice,
}

@Immutable
data class RuiAnnouncementSection(
    val indexLabel: String,
    val heading: String,
    val paragraphs: List<String>,
    val highlighted: Boolean = false,
)

@Immutable
data class RuiAnnouncement(
    val id: String,
    val version: Int,
    val kind: RuiAnnouncementKind,
    val title: String,
    val subtitle: String,
    val sections: List<RuiAnnouncementSection>,
    val primaryActionText: String,
    val secondaryActionText: String? = null,
    val enabled: Boolean = true,
    val publishDate: String = "",
)

/**
 * 西瓜公告弹窗系统与免责声明配置中心：
 * 1. 内置版本化首次启动免责门禁（[DISCLAIMER_VERSION]），同意一次后永久放行，除非未来主动递增条款版本号；
 * 2. 预留标准系统公告占位（[NoticePlaceholder]，默认关闭），后续开启或接入远端公告列表时直接复用弹窗链路。
 */
object RuiAnnouncements {
    const val DISCLAIMER_VERSION: Int = 1

    val Disclaimer: RuiAnnouncement = RuiAnnouncement(
        id = "mandatory_disclaimer_v1",
        version = DISCLAIMER_VERSION,
        kind = RuiAnnouncementKind.MandatoryDisclaimer,
        title = "免责声明与安全提示",
        subtitle = "继续使用「西瓜」前，请完整阅读以下条款与风险提示",
        sections = listOf(
            RuiAnnouncementSection(
                indexLabel = "01",
                heading = "非官方声明",
                paragraphs = listOf(
                    "「西瓜」为个人发起的非官方开源/技术交流项目，与奇瑞汽车股份有限公司及其旗下品牌（奇瑞、风云、星途、星纪元、捷途、iCAR 等）无任何官方合作、授权、赞助或隶属关系。项目中涉及的品牌标识、车型名称与外观资料均归原权利人所有，仅作学习与展示用途。",
                ),
            ),
            RuiAnnouncementSection(
                indexLabel = "02",
                heading = "账号安全红线（重点提示）",
                highlighted = true,
                paragraphs = listOf(
                    "请勿轻易使用任何第三方车控 App 登录您的真实奇瑞账号，日常用车及账号管理请优先使用奇瑞官方 App。",
                    "本项目内置免登录「演示模式」，建议仅通过演示模式体验界面与交互。如您仍自行选择在本项目或其他任意第三方车控 App 中输入并登录真实奇瑞账号（含密码、短信验证码或智云账号），即视为您充分知晓并自愿承担全部风险。凡因使用第三方车控 App 登录账号所引发的任何问题——包括但不限于账号异常、风控限流、登录互踢、功能受限、封号、凭据泄露、数据异常或第三方客户端造成的衍生风险——本项目及开发者均不承担任何直接或连带责任。",
                ),
            ),
            RuiAnnouncementSection(
                indexLabel = "03",
                heading = "技术特性说明（不构成安全保证）",
                paragraphs = listOf(
                    "本项目不架设任何账号中转服务器，本地会话凭据仅通过 Android 系统 Keystore 加密保存于用户设备。但该设计仅用于降低本地暴露面，不代表本项目具备官方级安全背书，亦无法避免奇瑞服务端协议变更、接口失效或风控策略触发所带来的影响。",
                ),
            ),
            RuiAnnouncementSection(
                indexLabel = "04",
                heading = "远程车控与人身财产安全",
                paragraphs = listOf(
                    "远程解锁、开关车窗/透气、开启尾门、远程启停、空调及座舱温控等均属于直接影响实车状态的物理控制操作。受网络延迟、云端回执异常或车端状态不同步影响，指令存在延迟、失败或状态回显滞后的可能。请务必在确认车辆周边环境安全的前提下谨慎操作，切勿将其用于安全关键场景；因远程控车导致的车辆损坏、财物遗失、进雨进水、电瓶亏电或其他人身与财产损失，均由使用者自行承担。",
                ),
            ),
            RuiAnnouncementSection(
                indexLabel = "05",
                heading = "合法合规与停止使用",
                paragraphs = listOf(
                    "本项目仅供个人技术学习与研究，严禁用于商业用途、恶意抓包、高频请求接口或任何违反法律法规及车企服务协议的行为。如原权利人认为本项目存在侵权或不当之处，请联系开发者，核实后将第一时间下架或删除相关内容。继续下载、安装、编译或使用本项目，即表示您已完整阅读并无条件同意本免责声明；若不同意，请立即停止使用并卸载。",
                ),
            ),
        ),
        primaryActionText = "同意并进入应用",
        secondaryActionText = "不同意并退出",
        enabled = true,
    )

    /**
     * 系统公告位占位模板（默认 enabled = false，不打扰用户）：
     * 后续发布版本更新、接口维护或重要公告时，只需启用或追加新条目即可自动在启动时单次弹出。
     */
    val NoticePlaceholder: RuiAnnouncement = RuiAnnouncement(
        id = "system_notice_placeholder_v1",
        version = 1,
        kind = RuiAnnouncementKind.Notice,
        title = "系统公告",
        subtitle = "版本更新与重要通知",
        sections = listOf(
            RuiAnnouncementSection(
                indexLabel = "01",
                heading = "公告通道已就绪",
                paragraphs = listOf(
                    "当前暂无待推送的系统公告。后续如有版本适配说明、功能更新或服务变更通知，将通过本公告系统展示。",
                ),
            ),
        ),
        primaryActionText = "我知道了",
        secondaryActionText = null,
        enabled = false,
    )

    val builtInNotices: List<RuiAnnouncement> = listOf(NoticePlaceholder)

    /**
     * 计算启动时应展示的最高优先级公告：
     * 1. 若尚未同意当前版本免责声明，强制优先返回 [Disclaimer]；
     * 2. 免责声明已同意后，返回首条已启用且用户尚未关闭的普通公告 [RuiAnnouncementKind.Notice]；
     * 3. 均已处理则返回 null，启动零打扰。
     */
    fun pendingStartupAnnouncement(
        settings: RuiUserSettings,
        extraNotices: List<RuiAnnouncement> = emptyList(),
    ): RuiAnnouncement? {
        if (settings.acceptedDisclaimerVersion < DISCLAIMER_VERSION) {
            return Disclaimer
        }
        return (builtInNotices + extraNotices).firstOrNull { notice ->
            notice.enabled &&
                notice.kind == RuiAnnouncementKind.Notice &&
                notice.id !in settings.dismissedAnnouncementIds
        }
    }

    /** 返回当前生效的普通系统公告列表（用于「我的 → 免责声明与公告」查看）。 */
    fun activeNotices(extraNotices: List<RuiAnnouncement> = emptyList()): List<RuiAnnouncement> =
        (builtInNotices + extraNotices).filter { it.enabled && it.kind == RuiAnnouncementKind.Notice }
}
