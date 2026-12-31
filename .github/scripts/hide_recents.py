import pathlib

root = pathlib.Path(".")
changed = []


def edit(path, old, new):
    p = root / path
    s = p.read_text(encoding="utf-8")
    if old not in s:
        raise SystemExit("pattern not found in " + path)
    p.write_text(s.replace(old, new, 1), encoding="utf-8")
    changed.append(path)


AS = "shared/src/commonMain/kotlin/dev/cluvex/zedsecure/domain/model/AppSettings.kt"
edit(AS,
     "    val killSwitch: Boolean = false,\n",
     "    val killSwitch: Boolean = false,\n\n    val hideFromRecents: Boolean = false,\n")

SR = "app/src/main/java/dev/cluvex/zedsecure/data/settings/SettingsRepository.kt"
edit(SR,
     '            killSwitch = prefs.getBoolean("kill_switch", d.killSwitch),\n',
     '            killSwitch = prefs.getBoolean("kill_switch", d.killSwitch),\n            hideFromRecents = prefs.getBoolean("hide_from_recents", d.hideFromRecents),\n')
edit(SR,
     '            putBoolean("kill_switch", s.killSwitch)\n',
     '            putBoolean("kill_switch", s.killSwitch)\n            putBoolean("hide_from_recents", s.hideFromRecents)\n')

SS = "shared/src/commonMain/kotlin/dev/cluvex/zedsecure/ui/settings/SettingsScreen.kt"
old_row = (
    "            SettingsSwitchRow(\n"
    "                title = stringResource(Res.string.kill_switch),\n"
    "                summary = stringResource(Res.string.kill_switch_sum),\n"
    "                checked = s.killSwitch,\n"
    "                onCheckedChange = { v -> onUpdate { it.copy(killSwitch = v) } },\n"
    "            )\n"
)
new_row = old_row + (
    "            SettingsSwitchRow(\n"
    "                title = stringResource(Res.string.title_pref_hide_from_recents),\n"
    "                summary = stringResource(Res.string.summary_pref_hide_from_recents),\n"
    "                checked = s.hideFromRecents,\n"
    "                onCheckedChange = { v -> onUpdate { it.copy(hideFromRecents = v) } },\n"
    "            )\n"
)
edit(SS, old_row, new_row)

MA = "app/src/main/java/dev/cluvex/zedsecure/MainActivity.kt"
edit(MA,
     "            val settings by repo.settings.collectAsStateWithLifecycle()\n",
     "            val settings by repo.settings.collectAsStateWithLifecycle()\n"
     "            val hideRecents = settings.hideFromRecents\n"
     "            androidx.compose.runtime.LaunchedEffect(hideRecents) {\n"
     "                runCatching {\n"
     "                    getSystemService(android.app.ActivityManager::class.java)\n"
     "                        ?.appTasks?.forEach { it.setExcludeFromRecents(hideRecents) }\n"
     "                }\n"
     "            }\n")


def add_strings(path, lines):
    p = root / path
    if not p.exists():
        raise SystemExit("missing " + path)
    s = p.read_text(encoding="utf-8")
    idx = s.rfind("</resources>")
    if idx == -1:
        raise SystemExit("no resources end in " + path)
    p.write_text(s[:idx] + lines + s[idx:], encoding="utf-8")
    changed.append(path)


base = "shared/src/commonMain/composeResources/values/strings.xml"
zh = "shared/src/commonMain/composeResources/values-zh/strings.xml"
add_strings(base, '\n    <string name="title_pref_hide_from_recents">Hide from recent apps</string>\n    <string name="summary_pref_hide_from_recents">Keep ZedSecure out of the Android recent-apps list, so its card does not appear when switching apps.</string>\n')
add_strings(zh, '\n    <string name="title_pref_hide_from_recents">在最近任务中隐藏</string>\n    <string name="summary_pref_hide_from_recents">让 ZedSecure 不出现在最近任务列表里，切换应用时看不到它的卡片。</string>\n')

print("patched:", changed)
