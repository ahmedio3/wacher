package com.aria.stream.ui.screens

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.rememberPressState

import com.aria.stream.ui.components.pressFeedback

import com.aria.stream.ui.components.floatingMaterial

import com.aria.stream.ui.components.PressTier

import com.aria.stream.utils.userMessageFor
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.auth.AuthManager
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.theme.PaletteSuccess
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aria.stream.ui.components.AriaButton

/**
 * Lets the signed-in user change the display name stored on the Firebase Auth
 * account. Saving only touches Firebase Auth (no database); the settings card
 * reads the new name back when this screen returns.
 */
@Composable
fun EditNameScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val auth = remember { FirebaseAuth.getInstance() }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var name by rememberSaveable { mutableStateOf(auth.currentUser?.displayName.orEmpty()) }
    var isSaving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(saved) {
        if (saved) {
            delay(900)
            onBackClick()
        }
    }

    fun submit() {
        val trimmed = name.trim()
        when {
            trimmed.isEmpty() -> {
                errorMessage = "الاسم مطلوب"
                return
            }
            trimmed.length < 2 -> {
                errorMessage = "يجب أن يكون الاسم حرفين على الأقل"
                return
            }
        }
        if (isSaving) return
        keyboard?.hide()
        errorMessage = null
        isSaving = true
        scope.launch {
            val result = AuthManager.updateDisplayName(trimmed)
            isSaving = false
            result.fold(
                onSuccess = {
                    name = trimmed
                    saved = true
                    try {
                        com.aria.stream.data.social.SocialRepository.syncProfile()
                    } catch (caught: Exception) {
                        if (caught is kotlinx.coroutines.CancellationException &&
                            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                        // the Auth name is already saved; the mirror can wait
                    }
                },
                onFailure = { e ->
                    errorMessage = userMessageFor(e, "تعذّر حفظ الاسم، حاول مرة أخرى")
                }
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        EditNameTopBar(onBackClick = onBackClick)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (auth.currentUser == null) {
                Text(
                    text = "سجّل الدخول أولًا لتعديل اسمك.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            } else {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "الاسم الظاهر",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )

                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                errorMessage = null
                            },
                            placeholder = { Text("اكتب اسمك") },
                            singleLine = true,
                            isError = errorMessage != null,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (errorMessage != null) {
                            Text(
                                text = errorMessage!!,
                                fontSize = 12.sp,
                                color = PaletteMutedRed
                            )
                        } else {
                            Text(
                                text = "حرفان على الأقل. يظهر هذا الاسم في الإعدادات وفي كل مكان يظهر فيه حسابك.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                            )
                        }
                    }
                }

                AriaButton(
                    onClick = { submit() },
                    enabled = !isSaving && !saved,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                        Text("جارٍ الحفظ...", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("حفظ", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (saved) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = AriaIcons.CheckmarkCircle,
                            contentDescription = null,
                            tint = PaletteSuccess,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "تم تحديث الاسم",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PaletteSuccess
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditNameTopBar(onBackClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(44.dp)
    ) {
        val (backInteraction, backPressed) = rememberPressState()
        IconButton(
            interactionSource = backInteraction,
            onClick = onBackClick,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(40.dp)
                .pressFeedback(backPressed, PressTier.Small)
                .floatingMaterial(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                .touchTargetAtLeast(44.dp)
        ) {
            Icon(
                imageVector = AriaIcons.ChevronRight,
                contentDescription = "رجوع",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        Text(
            text = "تعديل الاسم",
            modifier = Modifier.align(Alignment.Center),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
    }
}
