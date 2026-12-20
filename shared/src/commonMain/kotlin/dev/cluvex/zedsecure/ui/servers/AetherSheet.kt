@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.cluvex.zedsecure.ui.servers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.core.AetherApi
import dev.cluvex.zedsecure.core.AetherKeys
import dev.cluvex.zedsecure.domain.config.Aether
import dev.cluvex.zedsecure.domain.config.AetherCommand
import dev.cluvex.zedsecure.domain.config.AetherFingerprint
import dev.cluvex.zedsecure.domain.config.AetherProblem
import dev.cluvex.zedsecure.domain.config.AetherProfile
import dev.cluvex.zedsecure.domain.config.PsiphonConfigBuilder
import dev.cluvex.zedsecure.domain.config.VpnProfile
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.ui.components.PickerField
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import dev.cluvex.zedsecure.ui.platform.appVerticalScroll
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun AetherSheet(
    initial: AetherProfile? = null,
    initialName: String = "",
    profiles: List<VpnProfile> = emptyList(),
    sessionUsesAether: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (name: String, AetherProfile) -> Unit,
) {
    val platform = LocalPlatform.current
    val tools = platform.aetherTools
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initialName) }
    var p by remember { mutableStateOf(initial ?: AetherProfile()) }
    var otherOpen by remember { mutableStateOf(initial?.let { it.dns.isNotBlank() || it.exitLoc.isNotBlank() || it.command.isNotBlank() } ?: false) }
    var problem by remember { mutableStateOf<AetherProblem?>(null) }
    val log = remember { mutableStateListOf<String>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var keysRevision by remember { mutableStateOf(0) }
    var apiAddress by remember { mutableStateOf("") }
    var apiSni by remember { mutableStateOf("") }
    var apiHost by remember { mutableStateOf("") }
    var keyKind by remember { mutableStateOf(AetherKeys.kindOf(p.protocol)) }
    val busy = job?.isActive == true

    fun note(line: String) {
        log.add(line)
        while (log.size > 300) log.removeAt(0)
    }

    val exits = remember(profiles) {
        profiles.filter { it.canCarryChain && !it.isAether && !it.isCrossChain && !it.isAutoSelect }
    }
    val scanFound = stringResource(Res.string.aether_scan_found, "%s")
    val scanHops = stringResource(Res.string.aether_scan_found_hops, "%1", "%2")
    val scanNone = stringResource(Res.string.aether_scan_none)
    val keysDone = stringResource(Res.string.aether_keys_done)
    val keysFailed = stringResource(Res.string.aether_keys_failed, "%s")
    val disconnectFirst = stringResource(Res.string.aether_disconnect_first)
    val unavailable = stringResource(Res.string.aether_unavailable)

    ModalBottomSheet(
        onDismissRequest = { job?.cancel(); onDismiss() },
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .appVerticalScroll(rememberScrollState())
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.aether_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(Res.string.manual_remark)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (p.warpUsed) {
                Label(Res.string.aether_section_tunnel)
                PickerField(
                    label = stringResource(Res.string.aether_protocol),
                    options = Aether.PROTOCOLS.map { it to Aether.protocolLabel(it) },
                    selected = p.protocol,
                    onSelect = { p = p.copy(protocol = it); keyKind = AetherKeys.kindOf(it) },
                )
                if (p.overMasque) {
                    PickerField(
                        label = stringResource(Res.string.aether_transport),
                        options = listOf(Aether.TRANSPORT_H3 to "HTTP/3", Aether.TRANSPORT_H2 to "HTTP/2"),
                        selected = p.transport,
                        onSelect = { p = p.copy(transport = it) },
                    )
                }
                PickerField(
                    label = stringResource(Res.string.aether_scan_mode),
                    options = Aether.SCAN_MODES.map { it to scanLabel(it) },
                    selected = p.scanMode,
                    onSelect = { p = p.copy(scanMode = it) },
                )
                PickerField(
                    label = stringResource(Res.string.aether_ip),
                    options = listOf(
                        Aether.IP_V4 to "IPv4",
                        Aether.IP_V6 to "IPv6",
                        Aether.IP_BOTH to stringResource(Res.string.aether_ip_both),
                    ),
                    selected = p.ipVersion,
                    onSelect = { p = p.copy(ipVersion = it) },
                )

                Label(Res.string.aether_section_censorship)
                if (p.overMasque) {
                    Field(p.masqueSni, Res.string.aether_masque_sni, Res.string.aether_masque_sni_hint) { p = p.copy(masqueSni = it) }
                    if (p.onHttp2) {
                        SwitchRow(Res.string.aether_fragment, p.fragment) { p = p.copy(fragment = it) }
                        if (p.fragment) {
                            Field(p.fragmentSize, Res.string.aether_fragment_size) { p = p.copy(fragmentSize = it) }
                            Field(p.fragmentDelay, Res.string.aether_fragment_delay) { p = p.copy(fragmentDelay = it) }
                        }
                    }
                    SwitchRow(Res.string.aether_ech, p.ech) { p = p.copy(ech = it) }
                    if (p.ech) {
                        PresetField(p.echDns, Res.string.aether_ech_dns, Aether.ECH_DNS_PRESETS.map { it to it }, Aether.DEFAULT_ECH_DNS) {
                            p = p.copy(echDns = it)
                        }
                        PresetField(p.echDomain, Res.string.aether_ech_domain, Aether.ECH_DOMAIN_PRESETS.map { it to it }, Aether.DEFAULT_ECH_DOMAIN) {
                            p = p.copy(echDomain = it)
                        }
                    }
                    PickerField(
                        label = stringResource(Res.string.aether_fingerprint),
                        options = AetherFingerprint.entries.map { it.id to fingerprintLabel(it) },
                        selected = p.fingerprint,
                        onSelect = { p = p.copy(fingerprint = it) },
                    )
                    if (!p.onHttp2) {
                        PickerField(
                            label = stringResource(Res.string.aether_opener),
                            options = Aether.OPENERS.map { it to openerLabel(it) },
                            selected = p.opener,
                            onSelect = { p = p.copy(opener = it) },
                        )
                        Hint(Res.string.aether_opener_hint)
                    }
                }
                if (!p.onHttp2) {
                    PickerField(
                        label = stringResource(Res.string.aether_obfuscation),
                        options = Aether.OBFUSCATIONS.map { it to obfuscationLabel(it) },
                        selected = p.obfuscation,
                        onSelect = { p = p.copy(obfuscation = it) },
                    )
                }
                if (p.takesHandshakeVia) {
                    SwitchRow(Res.string.aether_handshake, p.handshakeRegion != null) { on ->
                        p = p.copy(handshakeVia = if (on) "DE" else "")
                    }
                    if (p.handshakeRegion != null) {
                        PsiphonCountryField(selected = p.handshakeVia, onSelect = { p = p.copy(handshakeVia = it) })
                        Hint(Res.string.aether_handshake_hint)
                    }
                }

                Label(Res.string.aether_section_endpoint)
                if (p.twoHops) {
                    Field(p.outer, Res.string.aether_outer, Res.string.aether_hop_hint) { p = p.copy(outer = it) }
                    Field(p.inner, Res.string.aether_inner, Res.string.aether_hop_hint) { p = p.copy(inner = it) }
                    if (p.protocol == Aether.PROTOCOL_WG_OVER_MASQUE) {
                        PresetField(
                            p.nat64,
                            Res.string.aether_nat64,
                            Aether.NAT64_PRESETS.map { it to it.ifEmpty { "auto" } },
                            "auto",
                        ) { p = p.copy(nat64 = it) }
                        Hint(Res.string.aether_nat64_hint)
                    }
                } else {
                    Field(p.endpoint, Res.string.aether_endpoint, Res.string.aether_endpoint_hint) { p = p.copy(endpoint = it) }
                }
                OutlinedButton(
                    enabled = !busy && tools?.supported == true,
                    onClick = {
                        if (sessionUsesAether) { platform.toast(disconnectFirst); return@OutlinedButton }
                        val target = tools ?: return@OutlinedButton
                        log.clear()
                        job = scope.launch {
                            target.scan(p) { note(it) }
                                .onSuccess { found ->
                                    p = when {
                                        found.outer.isNotEmpty() -> p.copy(outer = found.outer, inner = found.inner)
                                        else -> p.copy(endpoint = found.endpoint)
                                    }.let { if (found.sni.isNotEmpty()) it.copy(masqueSni = Aether.withSniFirst(it.masqueSni, found.sni)) else it }
                                    val text = if (found.outer.isNotEmpty()) scanHops.replace("%1", found.outer).replace("%2", found.inner)
                                    else scanFound.replace("%s", found.endpoint)
                                    note(text)
                                    platform.toast(text)
                                }
                                .onFailure { note(scanNone); platform.toast(scanNone) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(if (busy) Res.string.aether_scanning else Res.string.aether_scan)) }
            }

            Label(Res.string.aether_section_exit)
            if (p.psiphon == Aether.OFF && p.tor == Aether.OFF && !p.usesHandshakeVia) {
                PickerField(
                    label = stringResource(Res.string.aether_exit),
                    options = listOf("" to stringResource(Res.string.aether_exit_direct)) + exits.map { it.id to it.name },
                    selected = p.exitProfileId.takeIf { id -> exits.any { it.id == id } }.orEmpty(),
                    onSelect = { p = p.copy(exitProfileId = it) },
                )
                Hint(Res.string.aether_exit_hint)
                if (p.exitProfileId.isBlank()) {
                    PresetField(
                        p.finalMask,
                        Res.string.aether_final_mask,
                        Aether.FINAL_MASK_PRESETS.map { it to it },
                        "",
                    ) { p = p.copy(finalMask = it) }
                    if (p.connectsOverTcp) {
                        Field(
                            p.tcpUserTimeout.takeIf { it > 0 }?.toString().orEmpty(),
                            Res.string.aether_tcp_timeout,
                            number = true,
                        ) { text -> p = p.copy(tcpUserTimeout = text.filter(Char::isDigit).take(7).toIntOrNull() ?: 0) }
                    }
                }
            }
            if (p.exitProfileId.isBlank()) {
                PickerField(
                    label = stringResource(Res.string.aether_psiphon),
                    options = Aether.CARRIER_MODES.map { it to carrierLabel(it, psiphon = true) },
                    selected = p.psiphon,
                    onSelect = { p = p.copy(psiphon = it, tor = if (it != Aether.OFF) Aether.OFF else p.tor) },
                )
                if (p.psiphon != Aether.OFF || p.usesHandshakeVia) {
                    if (p.psiphon != Aether.OFF) PsiphonCountryField(selected = p.psiphonRegion, onSelect = { p = p.copy(psiphonRegion = it) })
                    PickerField(
                        label = stringResource(Res.string.psiphon_mode),
                        options = PsiphonConfigBuilder.MODES.map { it to it },
                        selected = p.psiphonMode,
                        onSelect = { p = p.copy(psiphonMode = it) },
                    )
                    if (p.psiphonMode != PsiphonConfigBuilder.MODE_DIRECT) {
                        Field(p.psiphonCdnIps, Res.string.psiphon_cdn_ips) { p = p.copy(psiphonCdnIps = it) }
                        if (p.psiphonCdnIps.isNotBlank()) Field(p.psiphonCdnSni, Res.string.psiphon_cdn_sni) { p = p.copy(psiphonCdnSni = it) }
                    }
                }
                PickerField(
                    label = stringResource(Res.string.aether_tor),
                    options = Aether.CARRIER_MODES.map { it to carrierLabel(it, psiphon = false) },
                    selected = p.tor,
                    onSelect = { p = p.copy(tor = it, psiphon = if (it != Aether.OFF) Aether.OFF else p.psiphon) },
                )
                if (p.tor != Aether.OFF) Hint(Res.string.aether_tor_note)
            }

            if (p.warpUsed) {
                Label(Res.string.aether_keys)
                val identities = remember(keysRevision, tools) { tools?.identities().orEmpty() }
                val wanted = AetherKeys.filesOf(p.protocol)
                val shown = identities.filter { it.file in wanted }
                if (shown.isEmpty()) {
                    Hint(Res.string.aether_keys_none)
                } else {
                    shown.forEach { id ->
                        Text(
                            stringResource(Res.string.aether_keys_device, id.deviceId.take(8) + "…") +
                                listOf(id.ipv4, id.ipv6).filter { it.isNotBlank() }.joinToString(prefix = " · ", separator = " · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                PickerField(
                    label = stringResource(Res.string.aether_keys_kind),
                    options = AetherKeys.KINDS.map { it to keyKindLabel(it) },
                    selected = keyKind,
                    onSelect = { keyKind = it },
                )
                PresetField(
                    apiAddress,
                    Res.string.aether_api_address,
                    AetherKeys.API_ADDRESSES.map { it to it.ifEmpty { stringResource(Res.string.aether_default) } },
                    "",
                ) { apiAddress = it }
                Field(apiSni, Res.string.aether_api_sni) { apiSni = it }
                Field(apiHost, Res.string.aether_api_host) { apiHost = it }
                OutlinedButton(
                    enabled = !busy && tools?.supported == true,
                    onClick = {
                        if (sessionUsesAether) { platform.toast(disconnectFirst); return@OutlinedButton }
                        val target = tools ?: return@OutlinedButton
                        log.clear()
                        job = scope.launch {
                            target.register(keyKind, AetherApi(apiAddress, apiSni, apiHost)) { note(it) }
                                .onSuccess { note(keysDone); platform.toast(keysDone) }
                                .onFailure { e ->
                                    val text = keysFailed.replace("%s", e.message.orEmpty())
                                    note(text)
                                    platform.toast(text)
                                }
                            keysRevision++
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(if (busy) Res.string.aether_keys_busy else Res.string.aether_keys_get)) }
            }
            if (tools?.supported != true) Hint(Res.string.aether_unavailable)

            if (log.isNotEmpty()) {
                Label(Res.string.aether_log)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState(), reverseScrolling = true)
                        .padding(10.dp),
                ) {
                    log.takeLast(120).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }

            TextButton(onClick = { otherOpen = !otherOpen }) { Text(stringResource(Res.string.aether_other)) }
            if (otherOpen) {
                if (p.warpUsed) {
                    Field(p.dns, Res.string.aether_dns, Res.string.aether_dns_hint) { p = p.copy(dns = it) }
                    Field(p.exitLoc, Res.string.aether_exit_loc, Res.string.aether_exit_loc_hint) { p = p.copy(exitLoc = it) }
                }
                OutlinedTextField(
                    value = p.command,
                    onValueChange = { p = p.copy(command = it) },
                    label = { Text(stringResource(Res.string.aether_command)) },
                    supportingText = { Text(stringResource(Res.string.aether_command_hint)) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { p = p.copy(command = AetherCommand.preview(p)) }) {
                    Text(stringResource(Res.string.aether_command_fill))
                }
            }

            problem?.let { Text(stringResource(problemText(it)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(
                onClick = {
                    val found = p.problem()
                    problem = found
                    if (found == null) {
                        job?.cancel()
                        onSave(name.trim(), p.normalized())
                    }
                },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Text(stringResource(Res.string.action_save), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Label(res: StringResource) {
    Text(
        stringResource(res),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun Hint(res: StringResource) {
    Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(res: StringResource, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(res), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Field(
    value: String,
    label: StringResource,
    hint: StringResource? = null,
    number: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        singleLine = true,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PresetField(
    value: String,
    label: StringResource,
    presets: List<Pair<String, String>>,
    placeholder: String,
    onChange: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(stringResource(label)) },
            placeholder = placeholder.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            presets.forEach { (preset, text) ->
                DropdownMenuItem(
                    text = { Text(text, maxLines = 2) },
                    onClick = {
                        onChange(preset)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun scanLabel(mode: String): String = stringResource(
    when (mode) {
        Aether.SCAN_TURBO -> Res.string.aether_scan_turbo
        Aether.SCAN_THOROUGH -> Res.string.aether_scan_thorough
        Aether.SCAN_VERIFIED -> Res.string.aether_scan_verified
        Aether.SCAN_IRONCLAD -> Res.string.aether_scan_ironclad
        else -> Res.string.aether_scan_balanced
    },
)

@Composable
private fun obfuscationLabel(value: String): String = when (value) {
    Aether.AUTO -> stringResource(Res.string.aether_automatic)
    Aether.OFF -> stringResource(Res.string.aether_off)
    "gfw" -> "GFW"
    else -> value.replaceFirstChar { it.uppercase() }
}

@Composable
private fun openerLabel(value: String): String = when (value) {
    Aether.AUTO -> stringResource(Res.string.aether_automatic)
    Aether.OFF -> stringResource(Res.string.aether_off)
    "stun" -> "STUN"
    else -> "QUIC v2"
}

private fun fingerprintLabel(fingerprint: AetherFingerprint): String = when (fingerprint) {
    AetherFingerprint.CHROME -> "Chrome"
    AetherFingerprint.CHROME_120 -> "Chrome 120"
    AetherFingerprint.FIREFOX -> "Firefox"
    AetherFingerprint.SEMI_PYTHON -> "Python"
    AetherFingerprint.GO -> "Go"
}

@Composable
private fun carrierLabel(mode: String, psiphon: Boolean): String = stringResource(
    when (mode) {
        Aether.CHAIN -> if (psiphon) Res.string.aether_carrier_chain_psiphon else Res.string.aether_carrier_chain_tor
        Aether.REVERSE -> if (psiphon) Res.string.aether_carrier_reverse_psiphon else Res.string.aether_carrier_reverse_tor
        Aether.ONLY -> if (psiphon) Res.string.aether_carrier_only_psiphon else Res.string.aether_carrier_only_tor
        else -> Res.string.aether_off
    },
)

@Composable
private fun keyKindLabel(kind: String): String = when (kind) {
    AetherKeys.ALL -> stringResource(Res.string.aether_keys_all)
    "masque" -> "MASQUE"
    "gool-classic" -> "WARP-in-WARP"
    "mim" -> "MASQUE-in-MASQUE"
    "gool" -> "WireGuard over MASQUE"
    else -> "WireGuard"
}

private fun problemText(problem: AetherProblem): StringResource = when (problem) {
    AetherProblem.TorAndPsiphon -> Res.string.aether_problem_tor_psiphon
    AetherProblem.ExitWithCarrier -> Res.string.aether_problem_exit_carrier
    AetherProblem.PsiphonNeedsMasque, AetherProblem.TorNeedsMasque -> Res.string.aether_problem_needs_masque
    AetherProblem.MasqueSni -> Res.string.aether_problem_sni
    AetherProblem.Fragment -> Res.string.aether_problem_fragment
    AetherProblem.Endpoint, AetherProblem.Hop -> Res.string.aether_problem_endpoint
    AetherProblem.SharedHop -> Res.string.aether_problem_shared_hop
    AetherProblem.Dns -> Res.string.aether_problem_dns
    AetherProblem.ExitLoc -> Res.string.aether_problem_exit_loc
    AetherProblem.Nat64 -> Res.string.aether_problem_nat64
    AetherProblem.EchDns -> Res.string.aether_problem_ech_dns
    AetherProblem.EchDomain -> Res.string.aether_problem_ech_domain
    AetherProblem.FinalMask -> Res.string.aether_problem_final_mask
    AetherProblem.Command -> Res.string.aether_problem_command
}
