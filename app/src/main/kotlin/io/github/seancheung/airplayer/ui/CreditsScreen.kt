package io.github.seancheung.airplayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.seancheung.airplayer.R

private val CreditsPanelBg = Color(0xFF121922)
private val CreditsFocusBg = Color(0xFF8CF5CA)
private val CreditsFocusFg = Color(0xFF0B1015)
private val CreditsTextPrimary = Color(0xFFF6F8FA)
private val CreditsTextSecondary = Color(0xFF9EABB8)
private val CreditsSectionLabel = Color(0xFF8899A8)
private val CreditsDivider = Color(0x16FFFFFF)

private data class CreditEntry(
    @StringRes val titleRes: Int,
    @StringRes val bodyRes: Int
)

private data class BundledLicenseDoc(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val assetPath: String
)

private val creditItems = listOf(
    CreditEntry(R.string.credit_app_title, R.string.credit_app_body),
    CreditEntry(R.string.credit_license_title, R.string.credit_license_body),
    CreditEntry(R.string.credit_native_title, R.string.credit_native_body),
    CreditEntry(R.string.credit_app_libs_title, R.string.credit_app_libs_body),
    CreditEntry(R.string.credit_trademarks_title, R.string.credit_trademarks_body)
)

private val bundledLicenses = listOf(
    BundledLicenseDoc(
        titleRes = R.string.license_doc_notices_title,
        subtitleRes = R.string.license_doc_notices_subtitle,
        assetPath = "THIRD_PARTY_NOTICES.md"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_gpl3_title,
        subtitleRes = R.string.license_doc_gpl3_subtitle,
        assetPath = "licenses/GPL-3.0.txt"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_lgpl21_title,
        subtitleRes = R.string.license_doc_lgpl21_subtitle,
        assetPath = "licenses/LGPL-2.1.txt"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_apache2_title,
        subtitleRes = R.string.license_doc_apache2_subtitle,
        assetPath = "licenses/Apache-2.0.txt"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_llhttp_title,
        subtitleRes = R.string.license_doc_llhttp_subtitle,
        assetPath = "licenses/llhttp.txt"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_csrp_title,
        subtitleRes = R.string.license_doc_csrp_subtitle,
        assetPath = "licenses/csrp.txt"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_jsmn_title,
        subtitleRes = R.string.license_doc_jsmn_subtitle,
        assetPath = "licenses/jsmn.txt"
    ),
    BundledLicenseDoc(
        titleRes = R.string.license_doc_openssl_cmake_title,
        subtitleRes = R.string.license_doc_openssl_cmake_subtitle,
        assetPath = "licenses/openssl-cmake.txt"
    )
)

@Composable
fun CreditsScreen(
    onOpenDocument: ((title: String, subtitle: String, assetPath: String) -> Unit)? = null
) {
    var inlineDoc by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    val activeInline = inlineDoc
    if (activeInline != null && onOpenDocument == null) {
        OfflineTextViewer(
            title = activeInline.first,
            subtitle = activeInline.second,
            assetPath = activeInline.third,
            onClose = { inlineDoc = null }
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(creditItems) { entry ->
            CreditCard(
                title = stringResource(entry.titleRes),
                body = stringResource(entry.bodyRes)
            )
        }

        item(key = "bundled_licenses_section") {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.section_bundled_licenses).uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp
                ),
                color = CreditsSectionLabel,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(CreditsPanelBg)
                    .border(1.dp, CreditsDivider, shape)
            ) {
                bundledLicenses.forEachIndexed { index, doc ->
                    val title = stringResource(doc.titleRes)
                    val subtitle = stringResource(doc.subtitleRes)
                    LicenseDocRow(
                        title = title,
                        subtitle = subtitle,
                        onClick = {
                            if (onOpenDocument != null) {
                                onOpenDocument(title, subtitle, doc.assetPath)
                            } else {
                                inlineDoc = Triple(title, subtitle, doc.assetPath)
                            }
                        }
                    )
                    if (index < bundledLicenses.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            thickness = 1.dp,
                            color = CreditsDivider
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditCard(title: String, body: String) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable(),
        colors = CardDefaults.cardColors(
            containerColor = if (focused) colors.primary else colors.surfaceVariant,
            contentColor = if (focused) colors.onPrimary else colors.onSurfaceVariant
        ),
        border = if (focused) BorderStroke(2.dp, colors.primary) else null
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(text = body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun LicenseDocRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val fgColor = if (focused) CreditsFocusFg else CreditsTextPrimary
    val subColor = if (focused) CreditsFocusFg.copy(alpha = 0.78f) else CreditsTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) CreditsFocusBg else Color.Transparent, shape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Description,
            contentDescription = null,
            tint = if (focused) CreditsFocusFg else CreditsFocusBg,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = subColor,
            modifier = Modifier.size(20.dp)
        )
    }
}
