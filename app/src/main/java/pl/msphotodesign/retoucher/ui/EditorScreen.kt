package pl.msphotodesign.retoucher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pl.msphotodesign.retoucher.EditorViewModel
import kotlin.math.roundToInt

private val SmallPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onAddToPrint: () -> Unit,
    onPrint: () -> Unit
) {
    var showPrint by remember { mutableStateOf(false) }
    if (showPrint) {
        PrintDialog(vm, onAddToPrint, onPrint) { showPrint = false }
    }
    val scope = rememberCoroutineScope()
    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        skipHiddenState = true
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var tab by remember { mutableIntStateOf(0) }

    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        containerColor = Palette.Obsidian,
        sheetContainerColor = Palette.Card,
        sheetContentColor = Palette.Text,
        sheetPeekHeight = 168.dp + navBar,
        sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        topBar = {
            TopToolbar(vm, onOpen, onExport) { showPrint = true }
        },
        sheetContent = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .padding(bottom = navBar)
            ) {
                PersonSelector(vm)
                TabRow(
                    selectedTabIndex = tab,
                    containerColor = Palette.Card,
                    contentColor = Palette.Gold
                ) {
                    listOf("Skóra", "Detale twarzy", "Światło i Kolor").forEachIndexed { i, title ->
                        Tab(
                            selected = tab == i,
                            onClick = {
                                tab = i
                                scope.launch { sheetState.expand() }
                            },
                            text = {
                                Text(
                                    title,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    color = if (tab == i) Palette.Gold else Palette.TextDim
                                )
                            }
                        )
                    }
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    when (tab) {
                        0 -> SkinTab(vm)
                        1 -> DetailsTab(vm)
                        else -> LightTab(vm)
                    }
                }
            }
        }
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            PhotoView(
                original = vm.original,
                preview = vm.preview,
                compareMode = vm.compareMode,
                modifier = Modifier.fillMaxSize()
            )
            if (vm.loading || vm.exporting) {
                Box(
                    Modifier.fillMaxSize().background(Color(0x99121214)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Palette.Gold)
                        Text(
                            if (vm.exporting) "Eksportowanie w pełnej rozdzielczości…" else "Wczytywanie i wykrywanie twarzy…",
                            color = Palette.Text,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopToolbar(vm: EditorViewModel, onOpen: () -> Unit, onExport: () -> Unit, onPrintMenu: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.Obsidian)
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "msphotodesign.pl",
                color = Palette.Gold,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(onClick = onPrintMenu, contentPadding = SmallPadding) {
                val n = vm.printQueue.size
                Text(
                    if (n > 0) "Drukuj ($n)" else "Drukuj",
                    color = Palette.Gold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onOpen,
                modifier = Modifier.weight(1f),
                contentPadding = SmallPadding,
                border = BorderStroke(1.dp, Palette.Outline)
            ) { Text("Otwórz", fontSize = 12.sp, maxLines = 1, color = Palette.Text) }

            val on = vm.compareMode
            OutlinedButton(
                onClick = { if (vm.hasImage) vm.compareMode = !vm.compareMode },
                modifier = Modifier.weight(1.45f),
                contentPadding = SmallPadding,
                border = BorderStroke(1.dp, if (on) Palette.Gold else Palette.Outline),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (on) Palette.Gold.copy(alpha = 0.18f) else Color.Transparent
                )
            ) {
                Text("Before | After", fontSize = 12.sp, maxLines = 1, color = if (on) Palette.Gold else Palette.Text)
            }

            OutlinedButton(
                onClick = { vm.reset() },
                modifier = Modifier.weight(1f),
                contentPadding = SmallPadding,
                border = BorderStroke(1.dp, Palette.Outline)
            ) { Text("Reset", fontSize = 12.sp, maxLines = 1, color = Palette.Text) }

            Button(
                onClick = onExport,
                enabled = vm.hasImage && !vm.exporting && !vm.loading,
                modifier = Modifier.weight(1.5f),
                contentPadding = SmallPadding,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Gold,
                    contentColor = Palette.Obsidian,
                    disabledContainerColor = Palette.Gold.copy(alpha = 0.3f),
                    disabledContentColor = Palette.Obsidian.copy(alpha = 0.6f)
                )
            ) { Text("Eksportuj JPG", fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun PersonSelector(vm: EditorViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (vm.faceCount == 0) {
            Text(
                if (vm.hasImage) "Nie wykryto twarzy – dostępne tylko Światło i Kolor" else "Wykryte osoby pojawią się tutaj",
                color = Palette.TextDim,
                fontSize = 12.sp
            )
        } else {
            val colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = Palette.Gold,
                selectedLabelColor = Palette.Obsidian,
                labelColor = Palette.Text
            )
            FilterChip(
                selected = vm.selected == -1,
                onClick = { vm.select(-1) },
                label = { Text("Wszystkie") },
                colors = colors
            )
            for (i in 0 until vm.faceCount) {
                FilterChip(
                    selected = vm.selected == i,
                    onClick = { vm.select(i) },
                    label = { Text("Osoba ${i + 1}") },
                    colors = colors
                )
            }
        }
    }
}

@Composable
private fun SkinTab(vm: EditorViewModel) {
    val p = vm.shownPerson
    val enabled = vm.faceCount > 0
    LabeledSlider("General", p.general, 0f..100f, enabled) { v -> vm.updatePerson { it.copy(general = v) } }
    LabeledSlider("Texture", p.texture, -50f..50f, enabled) { v -> vm.updatePerson { it.copy(texture = v) } }
    LabeledSlider("Shine Removal", p.shine, 0f..100f, enabled) { v -> vm.updatePerson { it.copy(shine = v) } }
    LabeledSlider("Tone Balance", p.tone, 0f..100f, enabled) { v -> vm.updatePerson { it.copy(tone = v) } }
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Zachowaj pieprzyki i piegi", color = Palette.Text, fontSize = 14.sp)
        Switch(
            checked = p.preserveMoles,
            onCheckedChange = { v -> vm.updatePerson { it.copy(preserveMoles = v) } },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Palette.Gold,
                checkedThumbColor = Palette.Obsidian,
                uncheckedTrackColor = Palette.Outline,
                uncheckedThumbColor = Palette.TextDim
            )
        )
    }
}

@Composable
private fun DetailsTab(vm: EditorViewModel) {
    val p = vm.shownPerson
    val enabled = vm.faceCount > 0
    LabeledSlider("Rozjaśnienie oczu", p.eyes, 0f..100f, enabled) { v -> vm.updatePerson { it.copy(eyes = v) } }
    LabeledSlider("Wybielanie zębów", p.teeth, 0f..100f, enabled) { v -> vm.updatePerson { it.copy(teeth = v) } }
    LabeledSlider("Wzmocnienie ust", p.lips, 0f..100f, enabled) { v -> vm.updatePerson { it.copy(lips = v) } }
}

@Composable
private fun LightTab(vm: EditorViewModel) {
    val g = vm.global
    val enabled = vm.hasImage
    LabeledSlider("Ekspozycja", g.exposure, -50f..50f, enabled) { v -> vm.updateGlobal { it.copy(exposure = v) } }
    LabeledSlider("Kontrast", g.contrast, -50f..50f, enabled) { v -> vm.updateGlobal { it.copy(contrast = v) } }
    LabeledSlider("Ciepło", g.warmth, -50f..50f, enabled) { v -> vm.updateGlobal { it.copy(warmth = v) } }
    LabeledSlider("Nasycenie", g.saturation, -50f..50f, enabled) { v -> vm.updateGlobal { it.copy(saturation = v) } }
    Text("Dotyczy całego zdjęcia.", color = Palette.TextDim, fontSize = 11.sp)
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit
) {
    val shown = value.roundToInt()
    val text = if (range.start < 0f && shown > 0) "+$shown" else "$shown"
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = Palette.Text, fontSize = 14.sp)
            Text(text, color = Palette.Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = Palette.Gold,
                activeTrackColor = Palette.Gold,
                inactiveTrackColor = Palette.Outline,
                disabledThumbColor = Palette.Outline,
                disabledActiveTrackColor = Palette.Outline,
                disabledInactiveTrackColor = Palette.CardHigh
            )
        )
    }
}

@Composable
private fun PrintDialog(
    vm: EditorViewModel,
    onAddToPrint: () -> Unit,
    onPrint: () -> Unit,
    onDismiss: () -> Unit
) {
    val queue = vm.printQueue
    val pages = (queue.size + 1) / 2
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Card,
        titleContentColor = Palette.Text,
        textContentColor = Palette.Text,
        title = { Text("Wydruk – Canon SELPHY CP1500", fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "2 zdjęcia na 1 stronie (pocztówka 100×148 mm). Drukarkę wybierzesz w systemowym oknie druku " +
                        "(SELPHY musi być w tej samej sieci Wi‑Fi, a w telefonie włączona usługa druku, np. Canon Print Service lub Mopria).",
                    color = Palette.TextDim,
                    fontSize = 12.sp
                )
                Text(
                    "W kolejce: ${queue.size} zdj. → $pages str.",
                    color = Palette.Gold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Button(
                    onClick = onAddToPrint,
                    enabled = vm.hasImage && !vm.exporting && !vm.loading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.CardHigh,
                        contentColor = Palette.Gold,
                        disabledContainerColor = Palette.CardHigh,
                        disabledContentColor = Palette.TextDim
                    )
                ) { Text("Dodaj bieżące zdjęcie do wydruku", fontSize = 13.sp) }
                queue.forEachIndexed { i, _ ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Zdjęcie ${i + 1} (strona ${i / 2 + 1})", fontSize = 13.sp)
                        TextButton(onClick = { vm.removeFromPrintQueue(i) }, contentPadding = SmallPadding) {
                            Text("Usuń", color = Palette.TextDim, fontSize = 12.sp)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Powiel zdjęcie, gdy na stronie jest jedno", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = vm.duplicateSingle,
                        onCheckedChange = { vm.duplicateSingle = it },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = Palette.Gold,
                            checkedThumbColor = Palette.Obsidian,
                            uncheckedTrackColor = Palette.Outline,
                            uncheckedThumbColor = Palette.TextDim
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onPrint()
                },
                enabled = queue.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Gold, contentColor = Palette.Obsidian)
            ) { Text("Drukuj", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.clearPrintQueue() }, enabled = queue.isNotEmpty()) {
                    Text("Wyczyść", color = Palette.TextDim)
                }
                TextButton(onClick = onDismiss) { Text("Zamknij", color = Palette.Gold) }
            }
        }
    )
}
