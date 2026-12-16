package dev.alder

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.alder.ui.AlderColors
import dev.alder.ui.AlderTheme
import dev.alder.ui.PinEntryDialog
import dev.alder.ui.QrCodeView
import dev.alder.ui.initAlderNetworkAndCache
import dev.alder.ui.setupEdgeToEdgeDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private enum class ProfileStep { PICKER, NAME, SIGN_IN }

class ProfilesActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdgeDark()
        initAlderNetworkAndCache(this)

        val profiles = Profiles.all(this)
        val again = intent.getStringExtra("signIn")?.let { id -> profiles.firstOrNull { it.id == id } }
        val unlockRequest = intent.getBooleanExtra(UNLOCK, false)
        val pick = intent.getBooleanExtra("pick", false)

        if (unlockRequest) {
            val pins = profiles.mapNotNull { it.pin }
            if (pins.isEmpty()) {
                setResult(RESULT_OK)
                finish()
                return
            }
            setContent {
                AlderTheme {
                    Box(Modifier.fillMaxSize().background(AlderColors.Base)) {
                        PinEntryDialog(
                            title = getString(R.string.clear_storage_title),
                            onDismiss = { setResult(RESULT_CANCELED); finish() },
                            onSubmit = { typed ->
                                (typed in pins).also { ok ->
                                    if (ok) {
                                        setResult(RESULT_OK)
                                        finish()
                                    }
                                }
                            },
                        )
                    }
                }
            }
            return
        }

        if (again == null && profiles.size == 1 && !pick) {
            val p = profiles[0]
            if (p.pin == null && !Profiles.signedOut(this, p.id)) {
                openHome(p)
                return
            }
        }

        val originProfileId = if (pick) {
            val storedActiveId = getSharedPreferences("account", MODE_PRIVATE).getString("active", null)
            pickerReturnProfile(profiles, storedActiveId)?.id
        } else null

        setContent {
            AlderTheme {
                ProfilesScreen(
                    initialProfile = again ?: if (profiles.size == 1 && !pick) profiles[0] else null,
                    startStep = when {
                        again != null -> if (again.pin != null) ProfileStep.PICKER else ProfileStep.SIGN_IN
                        profiles.isEmpty() -> ProfileStep.NAME
                        else -> ProfileStep.PICKER
                    },
                    originProfileId = originProfileId,
                    onOpenHome = ::openHome,
                    onExit = ::finish,
                )
            }
        }
    }

    private fun openHome(profile: Profile) {
        val previousActiveId = getSharedPreferences("account", MODE_PRIVATE).getString("active", null)
        WatchNext.invalidate()
        Profiles.setActive(this, profile.id)
        if (profile.pin != null || previousActiveId != profile.id) {
            val generation = WatchNext.currentGeneration()
            val appContext = applicationContext
            Screen.pool.execute { WatchNext.clearIfCurrent(appContext, generation) }
        }
        val home = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (hasValidTitleId(intent)) {
            startActivities(arrayOf(home, Intent(intent).setClass(this, DetailsActivity::class.java).setFlags(0)))
        } else {
            startActivity(home)
        }
        finish()
    }

    companion object {
        const val UNLOCK = "unlock"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilesScreen(
    initialProfile: Profile?,
    startStep: ProfileStep,
    originProfileId: String?,
    onOpenHome: (Profile) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(Profiles.all(context)) }
    var step by remember { mutableStateOf(startStep) }
    var draftName by remember { mutableStateOf("") }
    var draftColor by remember { mutableIntStateOf(Profiles.COLORS[0]) }
    var reauthProfile by remember { mutableStateOf(initialProfile) }
    var pinChallengeProfile by remember { mutableStateOf<Profile?>(null) }
    var pinChallengePurpose by remember { mutableStateOf<((Profile) -> Unit)?>(null) }
    var menuProfile by remember { mutableStateOf<Profile?>(null) }
    var renameTarget by remember { mutableStateOf<Profile?>(null) }
    var setPinTarget by remember { mutableStateOf<Profile?>(null) }

    fun enterProfile(p: Profile) {
        val action: (Profile) -> Unit = { unlocked ->
            if (Profiles.signedOut(context, unlocked.id)) {
                reauthProfile = unlocked
                step = ProfileStep.SIGN_IN
            } else {
                onOpenHome(unlocked)
            }
        }
        if (p.pin != null) {
            pinChallengeProfile = p
            pinChallengePurpose = action
        } else {
            action(p)
        }
    }

    LaunchedEffect(initialProfile, startStep) {
        if (initialProfile != null && startStep == ProfileStep.PICKER && initialProfile.pin != null) {
            enterProfile(initialProfile)
        }
    }

    BackHandler {
        when (step) {
            ProfileStep.SIGN_IN -> {
                if (reauthProfile != null && profiles.isNotEmpty()) step = ProfileStep.PICKER
                else step = ProfileStep.NAME
            }
            ProfileStep.NAME -> {
                if (profiles.isNotEmpty()) step = ProfileStep.PICKER
                else onExit()
            }
            ProfileStep.PICKER -> {
                val origin = pickerReturnProfile(profiles, originProfileId)
                if (origin != null) onOpenHome(origin) else onExit()
            }
        }
    }

    Surface(
        color = AlderColors.Base,
        modifier = Modifier.fillMaxSize().systemBarsPadding(),
    ) {
        when (step) {
            ProfileStep.PICKER -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Alder",
                        style = MaterialTheme.typography.displaySmall,
                        color = AlderColors.Tungsten,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.profiles_whos_watching),
                        style = MaterialTheme.typography.titleMedium,
                        color = AlderColors.TextSecondary,
                    )
                    Spacer(Modifier.height(28.dp))

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 136.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        items(profiles, key = { it.id }) { profile ->
                            ProfileTile(
                                profile = profile,
                                signedOut = Profiles.signedOut(context, profile.id),
                                onClick = { enterProfile(profile) },
                                onMoreClick = { menuProfile = profile },
                            )
                        }
                        if (profiles.size < Profiles.MAX) {
                            item {
                                AddProfileTile(
                                    onClick = {
                                        reauthProfile = null
                                        draftName = ""
                                        draftColor = Profiles.COLORS[profiles.size % Profiles.COLORS.size]
                                        step = ProfileStep.NAME
                                    },
                                )
                            }
                        }
                    }
                }
            }

            ProfileStep.NAME -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                ) {
                    if (profiles.isNotEmpty()) {
                        IconButton(onClick = { step = ProfileStep.PICKER }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.key_back))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.profiles_create_title), style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.profiles_create_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AlderColors.TextSecondary,
                    )
                    Spacer(Modifier.height(28.dp))

                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(Color(draftColor))
                            .align(Alignment.CenterHorizontally),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = draftName.trim().take(1).uppercase().ifEmpty { "?" },
                            style = MaterialTheme.typography.headlineMedium,
                            color = AlderColors.Base,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(20.dp))

                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { if (it.length <= 24) draftName = it },
                        label = { Text(stringResource(R.string.profiles_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.profiles_avatar_color), style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Profiles.COLORS.forEach { colorInt ->
                            val selected = colorInt == draftColor
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorInt))
                                    .then(
                                        if (selected) Modifier.border(3.dp, AlderColors.TextPrimary, CircleShape)
                                        else Modifier
                                    )
                                    .clickable { draftColor = colorInt },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = AlderColors.Base,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                    Button(
                        onClick = { step = ProfileStep.SIGN_IN },
                        enabled = draftName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AlderColors.Tungsten,
                            contentColor = AlderColors.Base,
                        ),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Text(stringResource(R.string.profiles_continue_signin))
                    }
                }
            }

            ProfileStep.SIGN_IN -> {
                SignInStep(
                    profileName = reauthProfile?.name ?: draftName.trim(),
                    onBack = {
                        if (reauthProfile != null && profiles.isNotEmpty()) step = ProfileStep.PICKER
                        else step = ProfileStep.NAME
                    },
                    onAuthorized = { authKey ->
                        val existing = reauthProfile
                        val active = if (existing != null) {
                            Profiles.signIn(context, existing.id, authKey)
                            Profiles.all(context).first { it.id == existing.id }
                        } else {
                            Profiles.add(context, draftName.trim(), authKey, draftColor)
                        }
                        profiles = Profiles.all(context)
                        onOpenHome(active)
                    },
                )
            }
        }
    }

    pinChallengeProfile?.let { target ->
        PinEntryDialog(
            title = target.name,
            onDismiss = {
                pinChallengeProfile = null
                pinChallengePurpose = null
            },
            onSubmit = { typed ->
                val ok = typed == target.pin
                if (ok) {
                    val action = pinChallengePurpose
                    pinChallengeProfile = null
                    pinChallengePurpose = null
                    action?.invoke(target)
                }
                ok
            },
        )
    }

    menuProfile?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { menuProfile = null },
            containerColor = AlderColors.Surface,
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = target.name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.profiles_rename)) },
                    leadingContent = { Icon(Icons.Rounded.Edit, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        menuProfile = null
                        if (target.pin != null) {
                            pinChallengeProfile = target
                            pinChallengePurpose = { renameTarget = it }
                        } else {
                            renameTarget = target
                        }
                    },
                )
                ListItem(
                    headlineContent = {
                        Text(
                            if (target.pin == null) stringResource(R.string.profiles_set_pin)
                            else stringResource(R.string.profiles_remove_pin)
                        )
                    },
                    leadingContent = { Icon(Icons.Rounded.Lock, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        menuProfile = null
                        if (target.pin != null) {
                            pinChallengeProfile = target
                            pinChallengePurpose = {
                                Profiles.update(context, it.id, clearPin = true)
                                profiles = Profiles.all(context)
                            }
                        } else {
                            setPinTarget = target
                        }
                    },
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.profiles_remove), color = AlderColors.Error) },
                    leadingContent = { Icon(Icons.Rounded.Delete, null, tint = AlderColors.Error) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        menuProfile = null
                        val doRemove: (Profile) -> Unit = { p ->
                            Profiles.remove(context, p.id)
                            profiles = Profiles.all(context)
                            if (profiles.isEmpty()) step = ProfileStep.NAME
                        }
                        if (target.pin != null) {
                            pinChallengeProfile = target
                            pinChallengePurpose = doRemove
                        } else {
                            doRemove(target)
                        }
                    },
                )
            }
        }
    }

    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = AlderColors.Surface,
            title = { Text(stringResource(R.string.profiles_rename)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { if (it.length <= 24) newName = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.profiles_name_label)) },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            Profiles.update(context, target.id, name = newName.trim())
                            profiles = Profiles.all(context)
                        }
                        renameTarget = null
                    },
                ) { Text(stringResource(R.string.action_save), color = AlderColors.Tungsten) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    setPinTarget?.let { target ->
        PinEntryDialog(
            title = stringResource(R.string.profiles_set_pin_for, target.name),
            onDismiss = { setPinTarget = null },
            onSubmit = { typed ->
                Profiles.update(context, target.id, pin = typed)
                profiles = Profiles.all(context)
                setPinTarget = null
                true
            },
        )
    }
}

@Composable
private fun ProfileTile(
    profile: Profile,
    signedOut: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    Surface(
        color = AlderColors.SurfaceElevated,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(16.dp)),
    ) {
        Box(modifier = Modifier.padding(14.dp)) {
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.align(Alignment.TopEnd).size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.profiles_options),
                    tint = AlderColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(Color(profile.color)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = profile.name.take(1).uppercase(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = AlderColors.Base,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (profile.pin != null) {
                        Surface(
                            shape = CircleShape,
                            color = AlderColors.Base,
                            modifier = Modifier.size(22.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = stringResource(R.string.profiles_pin_locked),
                                    tint = AlderColors.Tungsten,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (signedOut) {
                    Text(
                        text = stringResource(R.string.profiles_signin_required),
                        style = MaterialTheme.typography.labelSmall,
                        color = AlderColors.Error,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddProfileTile(onClick: () -> Unit) {
    Surface(
        color = AlderColors.Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .border(1.dp, AlderColors.Outline, RoundedCornerShape(16.dp)),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(AlderColors.SurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.profiles_add),
                    tint = AlderColors.Tungsten,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.profiles_add), style = MaterialTheme.typography.titleSmall, color = AlderColors.TextSecondary)
        }
    }
}

@Composable
private fun SignInStep(
    profileName: String,
    onBack: () -> Unit,
    onAuthorized: (String) -> Unit,
) {
    val context = LocalContext.current
    var link by remember { mutableStateOf<Stremio.Link?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshNonce) {
        link = null
        error = null
        val created = withContext(Dispatchers.IO) { runCatching { Stremio.createLink() } }
        created.onFailure {
            error = context.getString(R.string.profiles_signin_unreachable)
        }.onSuccess { createdLink ->
            link = createdLink
            while (isActive) {
                delay(2500)
                val auth = withContext(Dispatchers.IO) { runCatching { Stremio.readLink(createdLink.code) } }
                val key = auth.getOrNull()
                if (!key.isNullOrBlank()) {
                    onAuthorized(key)
                    break
                }
                val ex = auth.exceptionOrNull()
                if (ex is Stremio.ApiException && ex.code != 101) {
                    error = context.getString(R.string.profiles_signin_expired)
                    break
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.key_back))
            }
            Text(stringResource(R.string.profiles_signin_as, profileName), style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(24.dp))

        when {
            error != null -> {
                Text(error ?: "", color = AlderColors.Error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { refreshNonce++ }) { Text(stringResource(R.string.action_try_again)) }
            }
            link == null -> {
                CircularProgressIndicator(color = AlderColors.Tungsten)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.profiles_connecting), color = AlderColors.TextSecondary)
            }
            else -> {
                val activeLink = link!!
                Text(
                    text = stringResource(R.string.profiles_signin_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AlderColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeLink.url)))
                        }.onFailure {
                            Toast.makeText(context, context.getString(R.string.profiles_no_browser), Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AlderColors.Tungsten,
                        contentColor = AlderColors.Base,
                    ),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.profiles_open_signin))
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Stremio", activeLink.url))
                        Toast.makeText(context, context.getString(R.string.profiles_link_copied), Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.profiles_copy_link, activeLink.code), color = AlderColors.TextPrimary)
                }
                Spacer(Modifier.height(28.dp))
                QrCodeView(url = activeLink.url, modifier = Modifier.size(200.dp))
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = AlderColors.Tungsten,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.profiles_waiting_approval), style = MaterialTheme.typography.bodySmall, color = AlderColors.TextSecondary)
                }
            }
        }
    }
}

/**
 * The unlocked profile the picker may return to on Back, or null when no explicit unlocked origin exists.
 */
internal fun pickerReturnProfile(profiles: List<Profile>, originId: String?): Profile? =
    originId?.let { id -> profiles.firstOrNull { it.id == id && it.pin == null } }

/** True only when the launch intent carries a non-blank String title id for [DetailsActivity]. */
internal fun hasValidTitleId(intent: Intent?): Boolean =
    isValidTitleId { intent?.getStringExtra("id") }

internal fun isValidTitleId(readId: () -> String?): Boolean =
    !runCatching { readId() }.getOrNull().isNullOrBlank()
