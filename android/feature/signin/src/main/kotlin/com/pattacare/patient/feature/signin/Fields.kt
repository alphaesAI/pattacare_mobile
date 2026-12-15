package com.pattacare.patient.feature.signin

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.PattacareIcons

private val FieldShape = RoundedCornerShape(12.dp)

/**
 * The fields use `TextFieldState` with input rules. The rules (allowed characters, capitals for codes,
 * length) are applied inside the text field, together with the keyboard, so fast typing,
 * swipe typing and autofill never lose letters. Changing the text afterwards, in the screen
 * logic, fights the keyboard and can drop letters; that was found on the emulator.
 */
internal object HospitalNumberInput : InputTransformation {
    override fun TextFieldBuffer.transformInput() =
        replaceWith(InputRules.cleanHospitalNumber(asCharSequence().toString()))
}

internal object CodeInput : InputTransformation {
    override fun TextFieldBuffer.transformInput() = replaceWith(InputRules.cleanCode(asCharSequence().toString()))
}

private fun TextFieldBuffer.replaceWith(cleaned: String) {
    if (cleaned != asCharSequence().toString()) replace(0, length, cleaned)
}

/** Shows `K7QM3HXP` as `K7QM-3HXP`, the way the hospital writes it. The dash is not stored. */
internal object CodeOutput : OutputTransformation {
    private const val SPLIT = 4

    override fun TextFieldBuffer.transformOutput() {
        if (length > SPLIT) insert(SPLIT, "-")
    }
}

/**
 * One text field in Pattacare's style: the label above the box, an icon at the start, and an
 * error or hint under it, which screen readers read with the field.
 */
@Composable
internal fun PattacareField(
    state: TextFieldState,
    label: String,
    icon: Int,
    modifier: Modifier = Modifier,
    error: String? = null,
    hint: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onImeAction: () -> Unit = {},
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
) {
    OutlinedTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        labelPosition = TextFieldLabelPosition.Above(),
        label = { Text(label, style = MaterialTheme.typography.titleSmall) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp)) },
        supportingText = supporting(error, hint),
        isError = error != null,
        inputTransformation = inputTransformation,
        outputTransformation = outputTransformation,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = { onImeAction() },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = FieldShape,
        textStyle = MaterialTheme.typography.bodyLarge,
    )
}

private fun supporting(error: String?, hint: String?): (@Composable () -> Unit)? {
    val message = error?.ifEmpty { null } ?: hint ?: return null
    return {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun HospitalNumberField(
    state: TextFieldState,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    PattacareField(
        state = state,
        label = stringResource(R.string.signin_hospital_number),
        icon = PattacareIcons.IdCard,
        // Password managers save it as the user name.
        modifier = modifier.semantics { contentType = ContentType.Username },
        hint = stringResource(R.string.signin_hospital_number_hint),
        error = error,
        keyboardOptions =
        KeyboardOptions(
            // Not capitals: the number must keep its capital and small letters.
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Next,
        ),
        onImeAction = onNext,
        inputTransformation = HospitalNumberInput,
    )
}

@Composable
internal fun CodeField(
    state: TextFieldState,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    PattacareField(
        state = state,
        label = stringResource(R.string.signin_code),
        icon = PattacareIcons.Key,
        modifier = modifier,
        hint = stringResource(R.string.signin_code_hint),
        error = error,
        keyboardOptions =
        KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Next,
        ),
        onImeAction = onNext,
        inputTransformation = CodeInput,
        outputTransformation = CodeOutput,
    )
}

@Composable
internal fun PasswordField(
    state: TextFieldState,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.signin_password),
    isNew: Boolean = false,
    error: String? = null,
) {
    OutlinedSecureTextField(
        state = state,
        modifier =
        modifier
            .fillMaxWidth()
            .semantics { contentType = if (isNew) ContentType.NewPassword else ContentType.Password },
        labelPosition = TextFieldLabelPosition.Above(),
        label = { Text(label, style = MaterialTheme.typography.titleSmall) },
        placeholder = { Text(stringResource(R.string.signin_password_placeholder)) },
        leadingIcon = {
            Icon(painterResource(PattacareIcons.Lock), contentDescription = null, modifier = Modifier.size(22.dp))
        },
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    painterResource(if (visible) PattacareIcons.EyeOff else PattacareIcons.Eye),
                    contentDescription = stringResource(
                        if (visible) R.string.signin_hide_password else R.string.signin_show_password,
                    ),
                )
            }
        },
        supportingText = supporting(error, null),
        isError = error != null,
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        inputTransformation = InputTransformation.maxLength(InputRules.PASSWORD_MAX),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        onKeyboardAction = { onDone() },
        shape = FieldShape,
        textStyle = MaterialTheme.typography.bodyLarge,
    )
}
