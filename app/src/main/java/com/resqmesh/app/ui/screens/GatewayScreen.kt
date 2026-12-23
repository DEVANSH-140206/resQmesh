package com.resqmesh.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.gateway.auth.GatewayAuthState
import com.resqmesh.app.gateway.auth.GatewayTokenManager
import com.resqmesh.app.gateway.auth.SupabaseAuthResult
import com.resqmesh.app.gateway.model.GatewayOutboxItem
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.ui.components.EmptyStateCard
import com.resqmesh.app.ui.components.IconGateway
import com.resqmesh.app.ui.components.SectionHeader
import com.resqmesh.app.ui.theme.EmergencyRed
import com.resqmesh.app.ui.theme.InfoBlue
import com.resqmesh.app.ui.theme.ResQDarkBg
import com.resqmesh.app.ui.theme.ResQSurface
import com.resqmesh.app.ui.theme.ResQSurfaceBorder
import com.resqmesh.app.ui.theme.ResQSurfaceElevated
import com.resqmesh.app.ui.theme.SuccessGreen
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GatewayScreen(
    gatewayManager: GatewayUploadManager?,
    modifier: Modifier = Modifier
) {
    if (gatewayManager == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(ResQDarkBg)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            EmptyStateCard(
                title = "Gateway Subsystem Unavailable",
                description = "The gateway uplink manager is not initialized in the application container."
            )
        }
        return
    }

    val scope = rememberCoroutineScope()

    val role by gatewayManager.roleRepository.observeRole().collectAsState()
    val isOnline by gatewayManager.connectivityObserver.observeNetworkState().collectAsState(
        initial = gatewayManager.connectivityObserver.isOnline()
    )
    val outboxItems by gatewayManager.outboxRepository.observeOutbox().collectAsState(initial = emptyList())
    val lastError by gatewayManager.lastUploadError.collectAsState()
    val isUploading by gatewayManager.isUploading.collectAsState()

    val tokenManager = gatewayManager.tokenProvider as? GatewayTokenManager
    val authState by (tokenManager?.authState?.collectAsState() ?: remember { mutableStateOf<GatewayAuthState>(GatewayAuthState.Unauthenticated) })

    var adminEmail by remember { mutableStateOf("") }
    var adminPassword by remember { mutableStateOf("") }
    var isAuthenticating by remember { mutableStateOf(false) }
    var enrollmentError by remember { mutableStateOf<String?>(null) }

    val isGatewayActive = role == GatewayRole.GATEWAY_NODE

    val pendingCount = remember(outboxItems) {
        outboxItems.count {
            it.uploadStatus == GatewayUploadStatus.PENDING_UPLOAD ||
                    it.uploadStatus == GatewayUploadStatus.RETRY_PENDING
        }
    }
    val uploadedCount = remember(outboxItems) {
        outboxItems.count { it.uploadStatus == GatewayUploadStatus.UPLOADED }
    }
    val failedCount = remember(outboxItems) {
        outboxItems.count { it.uploadStatus == GatewayUploadStatus.UPLOAD_FAILED }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        // 1. Role Toggle & Gateway Master Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(
                        if (isGatewayActive) SuccessGreen.copy(alpha = 0.5f) else ResQSurfaceBorder
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconGateway(tint = if (isGatewayActive) SuccessGreen else TextMuted, size = 20.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "GATEWAY NODE ROLE",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.5.sp,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (isGatewayActive) "Active Uplink Gateway" else "Standard Mesh Peer (Gateway Disabled)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isGatewayActive) SuccessGreen else TextSecondary
                                )
                            }
                        }

                        Button(
                            onClick = {
                                val newRole = if (isGatewayActive) GatewayRole.NORMAL_NODE else GatewayRole.GATEWAY_NODE
                                gatewayManager.roleRepository.setRole(newRole)
                            },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isGatewayActive) SuccessGreen else ResQSurfaceElevated
                            )
                        ) {
                            Text(
                                text = if (isGatewayActive) "ENABLED" else "ENABLE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "When active, this device buffers incoming mesh emergency alerts into a persistent local outbox and uploads them to the Cloud Emergency Command Center when internet connectivity is detected.",
                        fontSize = 11.sp,
                        color = TextMuted,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        // 2. Gateway Enrollment & Supabase Auth Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(
                        when (authState) {
                            is GatewayAuthState.Authenticated -> SuccessGreen.copy(alpha = 0.5f)
                            is GatewayAuthState.AuthExpired -> WarningAmber.copy(alpha = 0.5f)
                            else -> ResQSurfaceBorder
                        }
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ADMINISTRATIVE GATEWAY ENROLLMENT",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            color = TextPrimary
                        )

                        // Auth state badge
                        val (badgeText, badgeBg, badgeFg) = when (val state = authState) {
                            is GatewayAuthState.Authenticated -> Triple("SIGNED IN (${state.role.uppercase()})", SuccessGreen.copy(alpha = 0.2f), SuccessGreen)
                            is GatewayAuthState.AuthExpired -> Triple("AUTH EXPIRED", WarningAmber.copy(alpha = 0.2f), WarningAmber)
                            is GatewayAuthState.Error -> Triple("ERROR", EmergencyRed.copy(alpha = 0.2f), EmergencyRed)
                            is GatewayAuthState.Unauthenticated -> Triple("SIGN-IN REQUIRED", ResQSurfaceElevated, TextSecondary)
                        }

                        Box(
                            modifier = Modifier
                                .background(badgeBg, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = badgeText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = badgeFg
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    when (val state = authState) {
                        is GatewayAuthState.Authenticated -> {
                            Text(
                                text = "Hardware-backed Android Keystore session active. Short-lived access tokens are cryptographically verified by Supabase and renewed proactively.",
                                fontSize = 11.sp,
                                color = TextSecondary,
                                lineHeight = 15.sp
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            val expiryStr = remember(state.expiresAt) {
                                SimpleDateFormat("HH:mm:ss dd-MMM-yyyy", Locale.getDefault()).format(Date(state.expiresAt))
                            }
                            Text(
                                text = "Session Valid Until: $expiryStr",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextMuted
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = {
                                    tokenManager?.clearSession()
                                    enrollmentError = null
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ResQSurfaceElevated)
                            ) {
                                Text("SIGN OUT / REVOKE SESSION", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        else -> {
                            Text(
                                text = "Authenticate using administratively pre-provisioned Supabase credentials. The server strictly authorizes the 'gateway' role. Offline mesh messaging continues unconditionally whether signed in or not.",
                                fontSize = 11.sp,
                                color = TextMuted,
                                lineHeight = 15.sp
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedTextField(
                                value = adminEmail,
                                onValueChange = { adminEmail = it },
                                label = { Text("Gateway Admin Email", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = InfoBlue,
                                    unfocusedBorderColor = ResQSurfaceBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            OutlinedTextField(
                                value = adminPassword,
                                onValueChange = { adminPassword = it },
                                label = { Text("Password", fontSize = 11.sp) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = InfoBlue,
                                    unfocusedBorderColor = ResQSurfaceBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )

                            val displayErr = enrollmentError ?: (authState as? GatewayAuthState.Error)?.message
                            if (!displayErr.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = displayErr,
                                    fontSize = 11.sp,
                                    color = EmergencyRed,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = {
                                    scope.launch {
                                        isAuthenticating = true
                                        enrollmentError = null
                                        val result = tokenManager?.signIn(
                                            supabaseUrl = gatewayManager.config.supabaseUrl,
                                            supabaseAnonKey = gatewayManager.config.supabaseAnonKey,
                                            email = adminEmail.trim(),
                                            password = adminPassword
                                        )
                                        isAuthenticating = false
                                        when (result) {
                                            is SupabaseAuthResult.Success -> {
                                                adminPassword = ""
                                            }
                                            is SupabaseAuthResult.AuthError -> {
                                                enrollmentError = result.message
                                            }
                                            is SupabaseAuthResult.NetworkError -> {
                                                enrollmentError = "Network error: ${result.message}"
                                            }
                                            null -> {
                                                enrollmentError = "Gateway token manager not initialized"
                                            }
                                        }
                                    }
                                },
                                enabled = !isAuthenticating && adminEmail.isNotBlank() && adminPassword.isNotBlank() && isOnline,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isAuthenticating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Authenticating Gateway...", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                } else {
                                    Text(
                                        text = if (!isOnline) "Internet Required for Sign-In" else "SIGN IN GATEWAY NODE",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Connectivity & Backend Configuration Diagnostics
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "NETWORK & CLOUD TELEMETRY",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                        color = TextPrimary
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    DiagnosticRow(
                        label = "Cellular / Wi-Fi Internet",
                        value = if (isOnline) "Connected (Ready for upload)" else "Offline (Outbox queuing)",
                        isOk = isOnline
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                    DiagnosticRow(
                        label = "Supabase Backend Configuration",
                        value = if (gatewayManager.config.isConfigured) "Configured (${gatewayManager.config.supabaseUrl.take(24)}...)" else "Missing credentials in local.properties",
                        isOk = gatewayManager.config.isConfigured
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                    DiagnosticRow(
                        label = "Gateway Station ID",
                        value = gatewayManager.config.gatewayId,
                        isOk = true,
                        isMonospace = true
                    )
                }
            }
        }

        // 3. Outbox Metrics & Manual Sync Action
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "GATEWAY OUTBOX QUEUE",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                        color = TextPrimary
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutboxMetricTile(
                            count = pendingCount,
                            label = "PENDING",
                            color = if (pendingCount > 0) WarningAmber else SuccessGreen,
                            modifier = Modifier.weight(1f)
                        )
                        OutboxMetricTile(
                            count = uploadedCount,
                            label = "UPLOADED",
                            color = SuccessGreen,
                            modifier = Modifier.weight(1f)
                        )
                        OutboxMetricTile(
                            count = failedCount,
                            label = "FAILED",
                            color = if (failedCount > 0) EmergencyRed else TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (lastError != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Last Upload Diagnostic: $lastError",
                            fontSize = 11.sp,
                            color = EmergencyRed,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Manual Upload Action Button
                    Button(
                        onClick = {
                            scope.launch { gatewayManager.triggerUploadBatch() }
                        },
                        enabled = isOnline && pendingCount > 0 && !isUploading,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = InfoBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        if (isUploading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Uploading Outbox Batch...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Text(
                                text = if (!isOnline) "Offline — Connect to Upload" else if (pendingCount == 0) "Outbox Queue Empty" else "Upload $pendingCount Incidents to Supabase",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // 4. Outbox Records Stream
        item {
            SectionHeader(
                title = "QUEUED OUTBOX ITEMS (${outboxItems.size})",
                statusColor = if (pendingCount > 0) WarningAmber else TextMuted
            )
        }

        if (outboxItems.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "Outbox Clean",
                    description = "No messages are currently queued in the local gateway outbox. Received mesh messages are queued here when gateway mode is enabled."
                )
            }
        } else {
            items(outboxItems, key = { it.messageId }) { item ->
                OutboxItemCard(item = item)
            }
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    isOk: Boolean,
    isMonospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, fontSize = 11.sp, color = TextSecondary)
            Text(
                text = value,
                fontSize = 11.sp,
                fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default,
                fontWeight = FontWeight.Bold,
                color = if (isOk) TextPrimary else WarningAmber
            )
        }

        Box(
            modifier = Modifier
                .size(8.dp)
                .background(if (isOk) SuccessGreen else WarningAmber, CircleShape)
        )
    }
}

@Composable
private fun OutboxMetricTile(
    count: Int,
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(ResQSurfaceElevated, RoundedCornerShape(8.dp))
            .border(1.dp, ResQSurfaceBorder, RoundedCornerShape(8.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "$count",
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = color
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun OutboxItemCard(item: GatewayOutboxItem) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val formattedTime = remember(item.receiptTimestamp) {
        formatter.format(Date(item.receiptTimestamp))
    }

    val (statusBg, statusText) = when (item.uploadStatus) {
        GatewayUploadStatus.UPLOADED -> Color(0xFF064E3B) to SuccessGreen
        GatewayUploadStatus.PENDING_UPLOAD,
        GatewayUploadStatus.UPLOADING -> Color(0xFF1E3A8A) to InfoBlue
        GatewayUploadStatus.RETRY_PENDING -> Color(0xFF451A03) to WarningAmber
        GatewayUploadStatus.UPLOAD_FAILED,
        GatewayUploadStatus.NOT_ELIGIBLE -> Color(0xFF450A0A) to EmergencyRed
    }

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = ResQSurface),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "MSG: ${item.messageId.take(12)}...",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Queued at $formattedTime • Attempts: ${item.attemptCount}",
                    fontSize = 10.sp,
                    color = TextMuted
                )
                if (item.lastError != null) {
                    Text(
                        text = "Error: ${item.lastError}",
                        fontSize = 10.sp,
                        color = EmergencyRed,
                        maxLines = 1
                    )
                }
            }

            Box(
                modifier = Modifier
                    .background(statusBg, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = item.uploadStatus.name.replace('_', ' '),
                    color = statusText,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}
