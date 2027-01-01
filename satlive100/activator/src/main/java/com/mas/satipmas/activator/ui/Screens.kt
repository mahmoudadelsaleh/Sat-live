package com.mas.satipmas.activator.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mas.satipmas.activator.CodeGen
import com.mas.satipmas.activator.History
import com.mas.satipmas.activator.KeyVault
import com.mas.satipmas.activator.PLANS
import com.mas.satipmas.activator.PLAN_EXTEND
import com.mas.satipmas.activator.R
import com.mas.satipmas.activator.Rec
import com.mas.satipmas.activator.Session
import com.mas.satipmas.activator.planById
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardShape = RoundedCornerShape(20.dp)
private val FieldShape = RoundedCornerShape(14.dp)
private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

/** يعزل الأرقام والتواريخ اللاتينية داخل نص عربي حتى لا ينقلب ترتيبها. */
private fun ltr(s: String): String = "\u2066" + s + "\u2069"

private val monoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 13.sp,
    lineHeight = 21.sp,
    letterSpacing = 0.6.sp,
    textDirection = TextDirection.Ltr
)

internal data class ResultUi(
    val grouped: String,
    val verified: Boolean,
    val planName: String,
    val device: String,
    val days: Int,
    val expiry: String,
    val price: Int,
    val extend: Boolean
)

@Composable
fun AppRoot() {
    if (Session.locked) LockScreen() else GeneratorScreen()
}

@Composable
private fun Brand(size: Int = 60) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .background(CardBg2, CircleShape)
            .border(1.dp, Line, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_mark),
            contentDescription = null,
            modifier = Modifier.size((size * 0.70f).dp)
        )
    }
}

@Composable
private fun LockScreen() {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun submit() {
        if (busy) return
        if (password.isEmpty()) {
            error = "اكتب كلمة السر"
            return
        }
        val attempt = password
        busy = true
        error = null
        scope.launch {
            val ok = withContext(Dispatchers.Default) { KeyVault.unlock(attempt) }
            busy = false
            if (ok) {
                password = ""
                Session.locked = false
            } else {
                password = ""
                error = "كلمة السر غير صحيحة"
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Brand(66)
            Spacer(Modifier.height(16.dp))
            Text(
                text = "SATipMAS Activator",
                color = OnBg,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "إصدار أكواد تفعيل SATipMAS",
                color = Muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
            Spacer(Modifier.height(26.dp))
            Surface(color = CardBg, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("كلمة السر", color = OnBg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "كلمة سر الأداة التي تفتح المفتاح الخاص",
                        color = Muted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            error = null
                        },
                        singleLine = true,
                        placeholder = { Text("••••••••", color = Muted, fontSize = 15.sp) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        isError = error != null,
                        shape = FieldShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    )
                    if (error != null) {
                        Text(
                            text = error ?: "",
                            color = Rose,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    Button(
                        onClick = { submit() },
                        enabled = !busy,
                        shape = FieldShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp)
                            .height(50.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = OnAmber
                            )
                        } else {
                            Text("فتح", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Text(
                text = "المفتاح الخاص مخزَّن داخل التطبيق مشفَّراً. لا تُحفظ كلمة السر، ولا يخرج أي شيء من الجهاز.",
                color = Muted,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp, start = 6.dp, end = 6.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneratorScreen() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var device by remember { mutableStateOf("") }
    var planId by remember { mutableStateOf(1) }
    var viewing by remember { mutableStateOf(true) }
    var daysText by remember { mutableStateOf("7") }
    var customDays by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ResultUi?>(null) }
    var history by remember { mutableStateOf(History.load(ctx)) }
    var expanded by remember { mutableStateOf(-1) }
    var askClear by remember { mutableStateOf(false) }
    val plan = planById(planId)

    fun generate() {
        val dev = CodeGen.parseDeviceCode(device)
        if (dev == null) {
            error = "كود الجهاز غير صحيح: 13 حرفاً (مثل JBSW-Y3DF-ORSX-Q)"
            return
        }
        val days = if (customDays && plan.days != 0) {
            daysText.trim().toIntOrNull() ?: -1
        } else {
            plan.days
        }
        if (days < 0 || days > 3650) {
            error = "عدد الأيام غير صحيح"
            return
        }
        val now = System.currentTimeMillis()
        val payload = CodeGen.buildPayload(plan.id, viewing, days, dev, now)
        val sig = KeyVault.sign(payload)
        if (sig == null) {
            KeyVault.lock()
            Session.locked = true
            return
        }
        val code = CodeGen.encodeCode(payload, sig)
        val ok = CodeGen.verify(payload, sig)
        val expiry = CodeGen.expiryMs(CodeGen.issuedDay(now), days)
        error = null
        result = ResultUi(
            grouped = CodeGen.formatCode(code),
            verified = ok,
            planName = plan.name,
            device = CodeGen.formatDeviceCode(dev),
            days = days,
            expiry = when {
                plan.id == PLAN_EXTEND -> "يُضاف على المتبقي"
                expiry == null -> "دائم"
                else -> dateFmt.format(Date(expiry))
            },
            price = plan.price,
            extend = plan.id == PLAN_EXTEND
        )
        History.add(
            ctx,
            Rec(
                device = CodeGen.formatDeviceCode(dev),
                plan = plan.name + (if (viewing) " + مشاهدة" else ""),
                days = days,
                viewing = viewing,
                issuedMs = now,
                code = code
            )
        )
        history = History.load(ctx)
        expanded = 0
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Header(onLock = {
                KeyVault.lock()
                Session.locked = true
            })
        }

        item {
            val ok = KeyVault.keyMatches
            Surface(
                color = if (ok) androidx.compose.ui.graphics.Color(0xFF10331F) else androidx.compose.ui.graphics.Color(0xFF3A1418),
                shape = CardShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (ok) {
                        "✓ المفتاح الخاص مطابق للمفتاح العام داخل التطبيق، فالأكواد اللي بتطلع هنا تُقبل فيه."
                    } else {
                        "⚠ المفتاح الخاص مش مطابق للمفتاح العام داخل التطبيق، والأكواد دي هترفض. استخدم المفتاح الصح."
                    },
                    color = if (ok) Mint else Rose,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        item {
            CardBox {
                Text("كود الجهاز", color = Amber, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "من شاشة التفعيل في تطبيق SATipMAS",
                    color = Muted,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
                OutlinedTextField(
                    value = device,
                    onValueChange = { raw ->
                        device = raw.uppercase(Locale.ROOT)
                            .filter { (it in 'A'..'Z') || (it in '2'..'7') || it == '-' }
                            .take(17)
                        error = null
                    },
                    singleLine = true,
                    placeholder = { Text("XXXX-XXXX-XXXXX", style = monoStyle, color = Muted) },
                    textStyle = monoStyle.copy(color = OnBg, fontSize = 16.sp, letterSpacing = 1.2.sp, textDirection = TextDirection.Rtl),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Next
                    ),
                    shape = FieldShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                )

                Text(
                    "الخطة",
                    color = Amber,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 16.dp)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    PLANS.forEach { p ->
                        FilterChip(
                            selected = planId == p.id,
                            onClick = {
                                planId = p.id
                                daysText = p.days.toString()
                                viewing = p.viewing
                                customDays = false
                                error = null
                            },
                            label = { Text(p.short, fontSize = 13.sp) },
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = plan.name,
                        color = OnBg,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(color = CardBg2, shape = RoundedCornerShape(9.dp)) {
                        Text(
                            text = plan.priceLabel,
                            color = Amber,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("مع المشاهدة", color = OnBg, fontSize = 14.sp)
                        Text(
                            if (viewing) "القناة تُعرض على الشاشة، وده حال كل الخطط" else "تحكم فقط بدون صورة، ومش من الخطط المتفق عليها",
                            color = if (viewing) Muted else Rose,
                            fontSize = 11.5.sp
                        )
                    }
                    Switch(checked = viewing, onCheckedChange = { viewing = it })
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("المدة", color = OnBg, fontSize = 14.sp)
                        Text(
                            if (plan.days == 0) "دائم، بدون تاريخ انتهاء" else "من الخطة: " + plan.days + " يوم",
                            color = Muted,
                            fontSize = 11.5.sp
                        )
                    }
                    Surface(color = CardBg2, shape = RoundedCornerShape(9.dp)) {
                        Text(
                            text = when {
                                plan.days == 0 -> "دائم"
                                customDays && daysText.isNotEmpty() -> daysText + " يوم"
                                else -> plan.days.toString() + " يوم"
                            },
                            color = Amber,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                if (plan.days != 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Text(
                            "مدة مخصصة",
                            color = Muted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = customDays, onCheckedChange = { on ->
                            customDays = on
                            if (!on) daysText = plan.days.toString()
                            error = null
                        })
                    }
                    if (customDays) {
                        OutlinedTextField(
                            value = daysText,
                            onValueChange = { txt ->
                                daysText = txt.filter { it.isDigit() }.take(4)
                                error = null
                            },
                            singleLine = true,
                            label = { Text("عدد الأيام") },
                            textStyle = monoStyle.copy(color = OnBg, fontSize = 15.sp, textDirection = TextDirection.Rtl),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { generate() }),
                            shape = FieldShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        )
                    }
                }

                if (error != null) {
                    Text(
                        text = error ?: "",
                        color = Rose,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }

                Button(
                    onClick = { generate() },
                    shape = FieldShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .height(52.dp)
                ) {
                    Text("إنشاء كود التفعيل", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        val r = result
        if (r != null) {
            item {
                ResultCard(
                    r = r,
                    onCopy = { copyText(ctx, "كود التفعيل", r.grouped) },
                    onShare = {
                        shareText(
                            ctx,
                            "كود التفعيل لجهازك:\n" + r.grouped +
                                "\nالخطة: " + r.planName +
                                "\nينتهي: " + r.expiry
                        )
                    }
                )
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "السجل",
                    color = Amber,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = history.size.toString() + " كود",
                    color = Muted,
                    fontSize = 12.sp
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = { askClear = true }) {
                        Text("مسح", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }

        if (history.isEmpty()) {
            item {
                Surface(color = CardBg, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "لا يوجد سجل بعد. الأكواد التي تصدرها تظهر هنا على هذا الجهاز فقط.",
                        color = Muted,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(history.size) { index ->
                val rec = history[index]
                Surface(color = CardBg, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .clickable { expanded = if (expanded == index) -1 else index }
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = rec.device,
                                style = monoStyle.copy(color = OnBg, fontSize = 13.sp),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = dateFmt.format(Date(rec.issuedMs)),
                                color = Muted,
                                fontSize = 11.5.sp,
                                style = TextStyle(textDirection = TextDirection.Ltr)
                            )
                        }
                        Text(
                            text = rec.plan + "، " +
                                (if (rec.days == 0) "دائم" else rec.days.toString() + " يوماً"),
                            color = Muted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                        if (expanded == index) {
                            HorizontalDivider(
                                color = Line,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                            SelectionContainer {
                                Text(
                                    text = CodeGen.formatCode(rec.code),
                                    style = monoStyle.copy(fontSize = 12.sp),
                                    color = Amber
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 10.dp)
                            ) {
                                OutlinedTextButton(
                                    label = "نسخ",
                                    modifier = Modifier.weight(1f)
                                ) {
                                    copyText(ctx, "كود التفعيل", CodeGen.formatCode(rec.code))
                                }
                                OutlinedTextButton(
                                    label = "مشاركة",
                                    modifier = Modifier.weight(1f)
                                ) {
                                    shareText(
                                        ctx,
                                        "كود التفعيل لجهازك:\n" + CodeGen.formatCode(rec.code) +
                                            "\nالخطة: " + rec.plan
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("مسح السجل؟") },
            text = { Text("سيُحذف سجل الأكواد من هذا الجهاز نهائياً.") },
            confirmButton = {
                TextButton(onClick = {
                    History.clear(ctx)
                    history = emptyList()
                    expanded = -1
                    askClear = false
                }) { Text("مسح", color = Rose) }
            },
            dismissButton = {
                TextButton(onClick = { askClear = false }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
internal fun ResultCard(r: ResultUi, onCopy: () -> Unit, onShare: () -> Unit) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "كود التفعيل",
                color = Amber,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            VerifyBadge(r.verified)
        }
        Surface(
            color = CodeBg,
            shape = FieldShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .border(1.dp, Line, FieldShape)
        ) {
            SelectionContainer {
                Text(
                    text = r.grouped,
                    style = monoStyle,
                    color = Amber,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
        Text(
            text = "الخطة: " + r.planName,
            color = OnBg,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 10.dp)
        )
        Text(
            text = when {
                r.extend -> "تمديد: يضيف " + r.days.toString() + " يوم على المتبقي"
                r.days == 0 -> "بدون تاريخ انتهاء"
                else -> "المدة: " + r.days.toString() + " يوماً، ينتهي " + ltr(r.expiry)
            },
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp)
        )
        Text(
            text = "الجهاز: " + ltr(r.device),
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
        ) {
            Button(onClick = onCopy, shape = FieldShape, modifier = Modifier.weight(1f)) {
                Text("نسخ الكود", fontSize = 14.sp)
            }
            OutlinedTextButton(label = "مشاركة", modifier = Modifier.weight(1f), onClick = onShare)
        }
    }
}

@Composable
private fun Header(onLock: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Brand(44)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                "SATipMAS Activator",
                color = OnBg,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Text("إصدار أكواد تفعيل SATipMAS", color = Muted, fontSize = 11.5.sp)
        }
        TextButton(onClick = onLock) {
            Text("قفل", color = Amber, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = CardBg, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun VerifyBadge(ok: Boolean) {
    val color = if (ok) Mint else Rose
    Surface(
        color = if (ok) androidx.compose.ui.graphics.Color(0xFF10331F) else androidx.compose.ui.graphics.Color(0xFF3A1418),
        shape = CircleShape
    ) {
        Text(
            text = if (ok) "✓ موقّع وصالح" else "✕ لم يُتحقق",
            color = color,
            fontSize = 11.5.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun OutlinedTextButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        shape = FieldShape,
        modifier = modifier.height(44.dp),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Text(label, fontSize = 14.sp, color = OnBg)
    }
}

private fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(ctx, "تم نسخ الكود", Toast.LENGTH_SHORT).show()
}

private fun shareText(ctx: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(intent, "مشاركة الكود"))
}
