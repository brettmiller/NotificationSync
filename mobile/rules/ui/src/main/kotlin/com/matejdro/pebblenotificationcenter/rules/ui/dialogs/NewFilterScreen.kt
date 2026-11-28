package com.matejdro.pebblenotificationcenter.rules.ui.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.airbnb.android.showkase.annotation.ShowkaseComposable
import com.matejdro.pebblenotificationcenter.rules.ui.R
import com.matejdro.pebblenotificationcenter.ui.components.AlertDialogInnerContent
import com.matejdro.pebblenotificationcenter.ui.debugging.PreviewTheme
import kotlinx.serialization.Serializable
import si.inova.kotlinova.compose.result.LocalResultPassingStore
import si.inova.kotlinova.compose.result.ResultKey
import si.inova.kotlinova.navigation.instructions.goBack
import si.inova.kotlinova.navigation.navigator.Navigator
import si.inova.kotlinova.navigation.screenkeys.DialogKey
import si.inova.kotlinova.navigation.screenkeys.ScreenKey
import si.inova.kotlinova.navigation.screens.InjectNavigationScreen
import si.inova.kotlinova.navigation.screens.Screen
import com.matejdro.pebblenotificationcenter.sharedresources.R as sharedR

/** Asks for a new filter's name and first pattern; nothing is saved unless a pattern is given. */
@InjectNavigationScreen
class NewFilterScreen(private val navigator: Navigator) : Screen<NewFilterScreenKey>() {
   @Composable
   override fun Content(key: NewFilterScreenKey) {
      val resultPassingStore = LocalResultPassingStore.current

      NewFilterScreenContent(
         dismiss = { navigator.goBack() },
         accept = { result ->
            navigator.goBack()
            resultPassingStore.sendResult(key.result, result)
         },
      )
   }
}

@Composable
private fun NewFilterScreenContent(
   dismiss: () -> Unit,
   accept: (NewFilterScreenKey.Result) -> Unit,
) {
   val nameState = rememberTextFieldState()
   val patternState = rememberTextFieldState()
   var excludeMatches by rememberSaveable { mutableStateOf(false) }
   val canAccept = patternState.text.isNotBlank() && runCatching { Regex(patternState.text.toString()) }.isSuccess
   val acceptIfValid = {
      if (canAccept) {
         accept(NewFilterScreenKey.Result(nameState.text.toString(), patternState.text.toString(), !excludeMatches))
      }
   }

   AlertDialogInnerContent(
      title = { Text(stringResource(R.string.add_filter)) },
      dismissButton = {
         TextButton(onClick = dismiss) {
            Text(stringResource(sharedR.string.cancel))
         }
      },
      confirmButton = {
         TextButton(onClick = acceptIfValid, enabled = canAccept) {
            Text(stringResource(sharedR.string.ok))
         }
      },
      content = {
         val focusRequester = remember { FocusRequester() }

         Column {
            TextField(
               nameState,
               Modifier
                  .fillMaxWidth()
                  .focusRequester(focusRequester),
               label = { Text(stringResource(R.string.filter_name_optional)) },
               keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
               lineLimits = TextFieldLineLimits.SingleLine,
            )

            TextField(
               patternState,
               Modifier
                  .fillMaxWidth()
                  .padding(top = 8.dp),
               label = { Text(stringResource(R.string.enter_regular_expression)) },
               onKeyboardAction = { acceptIfValid() },
               keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
               lineLimits = TextFieldLineLimits.SingleLine,
            )

            Row(
               Modifier
                  .fillMaxWidth()
                  .padding(top = 8.dp)
                  .toggleable(value = excludeMatches, role = Role.Checkbox, onValueChange = { excludeMatches = it }),
               verticalAlignment = Alignment.CenterVertically,
            ) {
               Checkbox(checked = excludeMatches, onCheckedChange = null)
               Text(stringResource(R.string.filter_exclude_matches), Modifier.padding(start = 8.dp))
            }
         }

         LaunchedEffect(Unit) {
            focusRequester.requestFocus()
         }
      },
   )
}

@ShowkaseComposable(group = "test")
@Composable
@Preview
internal fun NewFilterScreenPreview() {
   PreviewTheme {
      Box {
         NewFilterScreenContent({}, {})
      }
   }
}

@Serializable
data class NewFilterScreenKey(
   val result: ResultKey<Result>,
) : ScreenKey(), DialogKey {
   @Serializable
   data class Result(val name: String, val pattern: String, val whitelist: Boolean)
}
