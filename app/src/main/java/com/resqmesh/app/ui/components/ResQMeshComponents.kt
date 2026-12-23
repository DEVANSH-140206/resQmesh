package com.resqmesh.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.ui.navigation.ResQMeshTab
import com.resqmesh.app.ui.theme.EmergencyRed
import com.resqmesh.app.ui.theme.EmergencyRedContainer
import com.resqmesh.app.ui.theme.InfoBlue
import com.resqmesh.app.ui.theme.ResQDarkBg
import com.resqmesh.app.ui.theme.ResQOutline
import com.resqmesh.app.ui.theme.ResQSurface
import com.resqmesh.app.ui.theme.ResQSurfaceBorder
import com.resqmesh.app.ui.theme.ResQSurfaceElevated
import com.resqmesh.app.ui.theme.SuccessGreen
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.theme.WarningAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResQMeshTopBar(
    title: String = "RESQMESH",
    subtitle: String = "EMERGENCY MESH DISPATCH",
    isOnline: Boolean = false,
    onBack: (() -> Unit)? = null
) {
    TopAppBar(
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp,
                            letterSpacing = 1.sp,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = subtitle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp,
                        color = TextSecondary
                    )
                }

                // Connectivity Indicator Pill
                Box(
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .background(
                            if (isOnline) Color(0xFF064E3B) else Color(0xFF451A03),
                            RoundedCornerShape(12.dp)
                        )
                        .border(
                            1.dp,
                            if (isOnline) SuccessGreen else WarningAmber,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(if (isOnline) SuccessGreen else WarningAmber, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isOnline) "ONLINE" else "MESH ONLY",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isOnline) SuccessGreen else WarningAmber
                        )
                    }
                }
            }
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    IconBack(tint = TextPrimary)
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = ResQDarkBg
        )
    )
}

@Composable
fun ResQMeshBottomNav(
    selectedTab: ResQMeshTab,
    onSelectTab: (ResQMeshTab) -> Unit,
    modifier: Modifier = Modifier,
    alertBadgeCount: Int = 0
) {
    NavigationBar(
        containerColor = ResQSurface,
        tonalElevation = 8.dp,
        modifier = modifier
    ) {
        ResQMeshTab.entries.forEach { tab ->
            val isSelected = tab == selectedTab
            val iconTint = if (isSelected) TextPrimary else TextMuted

            NavigationBarItem(
                selected = isSelected,
                onClick = { onSelectTab(tab) },
                icon = {
                    Box {
                        when (tab) {
                            ResQMeshTab.HOME -> IconHome(tint = iconTint)
                            ResQMeshTab.NEARBY -> IconMesh(tint = iconTint)
                            ResQMeshTab.JOURNEY -> IconRoute(tint = iconTint)
                        }
                        if (tab == ResQMeshTab.JOURNEY && alertBadgeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .background(EmergencyRed, CircleShape)
                            )
                        }
                    }
                },
                label = {
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = TextPrimary,
                    selectedTextColor = TextPrimary,
                    indicatorColor = EmergencyRedContainer,
                    unselectedIconColor = TextMuted,
                    unselectedTextColor = TextMuted
                )
            )
        }
    }
}

@Composable
fun PriorityBadge(priority: EmergencyPriority, modifier: Modifier = Modifier) {
    val (bgColor, textColor) = when (priority) {
        EmergencyPriority.CRITICAL -> EmergencyRed to Color.White
        EmergencyPriority.HIGH -> WarningAmber to Color.Black
        EmergencyPriority.MEDIUM -> InfoBlue to Color.White
        EmergencyPriority.LOW -> SuccessGreen to Color.White
    }

    Box(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = priority.name,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black
        )
    }
}

@Composable
fun StatusBadge(status: DeliveryStatus, modifier: Modifier = Modifier) {
    val (bgColor, textColor) = when (status) {
        DeliveryStatus.SENT,
        DeliveryStatus.TRANSFERRED_TO_PEER,
        DeliveryStatus.FORWARDED,
        DeliveryStatus.ACK_RECEIVED -> Color(0xFF064E3B) to SuccessGreen

        DeliveryStatus.PENDING_SEND,
        DeliveryStatus.PENDING_FORWARD,
        DeliveryStatus.SENDING -> Color(0xFF1E3A8A) to InfoBlue

        DeliveryStatus.RETRY_PENDING -> Color(0xFF451A03) to WarningAmber

        DeliveryStatus.FAILED,
        DeliveryStatus.EXPIRED -> Color(0xFF450A0A) to EmergencyRed

        DeliveryStatus.IDLE -> ResQSurfaceElevated to TextMuted
    }

    Box(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(4.dp))
            .border(0.5.dp, textColor.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = status.name.replace('_', ' '),
            color = textColor,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
fun OriginBadge(origin: MessageOrigin, modifier: Modifier = Modifier) {
    val isLocal = origin == MessageOrigin.CREATED_LOCALLY
    val text = if (isLocal) "LOCAL SOS" else "RELAYED"
    val color = if (isLocal) InfoBlue else WarningAmber

    Box(
        modifier = modifier
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun EmergencyTypeBadge(type: EmergencyType, modifier: Modifier = Modifier) {
    val color = when (type) {
        EmergencyType.SOS, EmergencyType.TRAPPED_PERSON, EmergencyType.VIOLENCE_SECURITY -> EmergencyRed
        EmergencyType.MEDICAL, EmergencyType.FIRE -> WarningAmber
        EmergencyType.ACCIDENT, EmergencyType.NATURAL_DISASTER -> InfoBlue
        EmergencyType.OTHER -> TextSecondary
    }

    Box(
        modifier = modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = type.name.replace('_', ' '),
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    statusColor: Color = InfoBlue,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(statusColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }

        if (actionText != null && onAction != null) {
            Text(
                text = actionText,
                fontSize = 12.sp,
                color = InfoBlue,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { onAction() }
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ResQSurface),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                fontSize = 12.sp,
                color = TextMuted,
                lineHeight = 16.sp
            )
        }
    }
}
