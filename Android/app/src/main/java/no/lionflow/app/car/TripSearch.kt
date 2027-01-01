package no.lionflow.app.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import no.lionflow.app.R
import no.lionflow.app.car.ui.ListModel
import no.lionflow.app.nav.NavPoint
import no.lionflow.app.nav.Navigator
import no.lionflow.app.plan.PlanApi
import no.lionflow.app.plan.Place
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.l10n.tr

/**
 * Search for a destination in the car, by the on-screen keyboard or by voice. While driving it listens at once, in the
 * language of the country the car is in; the microphone button listens (again), or stops.
 * Picking a place plans the trip from where the car is, with its battery now, and shows it (see [TripScreen]); or,
 * when that was asked for, starts the navigation there or adds it as a stop ([Goal]).
 *
 * With [only], a search that finds just one place goes straight on with it. With [keyboard], it is ready to be typed in.
 */
internal class TripSearchScreen(ctx: CarContext, private val ui: CarUi, first: String = "", private val goal: Goal = Goal.PLAN, private val only: Boolean = false, keyboard: Boolean = false) : Screen(ctx) {
    enum class Goal { PLAN, DRIVE, STOP }

    companion object {
        /**
         * The page to open for a new destination: LionFlow's own ([WhereToScreen]), whose microphone listens in the
         * language chosen in Settings. Android Auto's search page where the car has no microphone for it.
         */
        fun open(ctx: CarContext, ui: CarUi): Screen = if (!ui.plain && CarVoice.possible(ctx)) WhereToScreen(ctx, ui) else TripSearchScreen(ctx, ui)

        /** Places for [words], near where the car is now: the phone's position when there is one, else where the car last reported to be. */
        suspend fun find(ui: CarUi, words: String): List<Place> {
            val fix = ui.guard.fix.value; val st = CarHub.status.value
            return try { PlanApi.search(words.trim(), fix?.latitude ?: st?.lat, fix?.longitude ?: st?.lon, L10n.lang) }
                catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        }

        /** Before anything is looked for: home and the known chargers (from charging costs on the phone), then the places starred in the trip planner. */
        fun kept(ctx: CarContext): List<Pair<Place, Int>> {
            val cfg = no.lionflow.app.model.ChargeLog.places.value
            val chargePlaces = (listOfNotNull(cfg.home?.let { it.copy(name = it.name.ifBlank { tr("Home") }) }) + cfg.known)
                .filter { it.lat != null && it.lon != null }
                .map { Place(it.name.ifBlank { tr("Known charger") }, it.address, it.lat!!, it.lon!!) to R.drawable.ic_car_charger }
            val saved = try {
                val a = org.json.JSONArray(CarHub.app(ctx).settings.raw("planSaved").ifBlank { "[]" })
                (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Place(o.optString("n"), o.optString("d"), o.getDouble("la"), o.getDouble("lo"), o.optString("c")) } }
            } catch (_: Exception) { emptyList() }
            val starred = saved.filter { sp -> chargePlaces.none { (cp, _) -> no.lionflow.app.plan.Geo.km(cp.lat, cp.lon, sp.lat, sp.lon) < 0.1 } }
            return chargePlaces + starred.map { it to R.drawable.ic_car_star }
        }

        /** Goes on with a place that was picked or asked for. */
        fun go(ctx: CarContext, ui: CarUi, p: Place, goal: Goal) {
            val screens = ctx.getCarService(androidx.car.app.ScreenManager::class.java)
            val point = NavPoint(p.name, p.lat, p.lon)
            when {
                goal == Goal.STOP && Navigator.active -> { Navigator.addStop(point); Drive.show(ctx, ui) }
                // The plan is about the battery: a car that only burns fuel sets off at once.
                goal == Goal.DRIVE || goal == Goal.STOP || CarHub.status.value?.energyType == "Fuel" -> Drive.to(ctx, ui, listOf(point))
                else -> screens.push(TripScreen.plan(ctx, ui, p))
            }
        }
    }

    private var query = ""
    private var results: List<Place> = emptyList()
    private var loading = false
    private var job: Job? = null

    /** What was understood when the driver spoke, shown in the field. */
    private var heard = ""
    private var stopListening: (() -> Unit)? = null

    /**
     * The driver is typing on the car's keyboard. Every new template tells Android Auto anew whether the keyboard is up,
     * and one that is loading takes it away: so while typing it stays up, and nothing is sent until there are places to show.
     */
    private var typing = keyboard
    /** What is typed hasn't been looked for yet, or the answer hasn't come. */
    private var pending = false

    init {
        if (first.isNotBlank()) search(first, true)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var opened = false
            override fun onStart(owner: LifecycleOwner) {
                Where.warm(carContext) { }
                if (opened) return
                opened = true
                // Nobody types while driving, so there the search listens as it opens.
                if (first.isBlank() && !typing && (ui.guard.speed.value ?: 0f) > 1.5f && CarVoice.possible(carContext) && CarVoice.allowed(carContext)) speak()
            }
            override fun onStop(owner: LifecycleOwner) { hush(); typing = false }
        })
    }

    private fun hush() { stopListening?.invoke(); stopListening = null }

    /** Listens for a place; a second tap stops it. */
    private fun speak() {
        typing = false
        if (stopListening != null) { hush(); invalidate(); return }
        if (!CarVoice.allowed(carContext)) {
            // The question comes up on the phone, so it is only asked while the car is parked.
            if (ui.guard.parked.value) CarVoice.ask(carContext) { ok -> if (ok && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) speak() }
            else CarToast.makeText(carContext, tr("Allow the microphone for LionFlow on the phone first"), CarToast.LENGTH_LONG).show()
            return
        }
        stopListening = CarVoice.listen(carContext, Where.speechLanguage(carContext), { ui.log(it) }) { said ->
            stopListening = null
            val places = said.map { Spoken.place(it) }.filter { it.length >= 2 }.distinctBy { it.lowercase() }.take(3)
            if (places.isNotEmpty()) { heard = places[0]; search(places[0], true, places.drop(1)) }
            else { CarToast.makeText(carContext, tr("Didn't catch that. Try again, or type."), CarToast.LENGTH_LONG).show(); invalidate() }
        }
        invalidate()
    }

    /** Looks for [q], or, when there is no such place, for the first of [others] that there is. */
    private fun search(q: String, now: Boolean, others: List<String> = emptyList()) {
        val had = query.trim().length >= 2
        query = q
        job?.cancel()
        // The first letter changes nothing on the screen.
        if (q.trim().length < 2) { results = emptyList(); loading = false; pending = false; if (had || !typing) invalidate(); return }
        pending = true
        job = lifecycleScope.launch {
            if (!now) delay(400)
            loading = true; if (!typing) invalidate()
            for (words in listOf(q) + others) {
                results = find(ui, words)
                if (results.isNotEmpty()) { if (words != q) { heard = words; query = words }; break }
            }
            loading = false; pending = false
            if (only && now && results.size == 1) { ui.safe("going there") { go(carContext, ui, results[0], goal) }; return@launch }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val list = ItemList.Builder()
        // While the first places for what is typed are on their way, what was there stays.
        val asked = query.trim().length >= 2 && !(typing && results.isEmpty() && pending)
        if (results.isEmpty() && asked && !loading) list.setNoItemsMessage(tr("No places found"))
        val shown: List<Pair<Place, Int>> = if (asked) results.map { it to R.drawable.ic_car_route } else kept(carContext)
        if (!asked && shown.isEmpty()) list.setNoItemsMessage(tr("No starred places yet."))
        for ((p, ic) in shown.take(12)) {
            list.addItem(Row.Builder().setTitle(p.name.ifBlank { "—" }).apply { if (p.detail.isNotBlank()) addText(p.detail) }
                .setImage(carContext.icon(ic))
                .setOnClickListener { ui.safe("opening the trip") { go(carContext, ui, p, goal) } }.build())
        }
        val b = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) {
                // The field itself is empty while and after speaking; that doesn't stop it or clear what was found.
                if (searchText.isBlank() && (stopListening != null || heard.isNotEmpty()) || searchText.isNotBlank() && (searchText == heard || searchText == query)) return
                hush(); heard = ""; typing = true; search(searchText, false)
            }
            override fun onSearchSubmitted(searchText: String) { hush(); heard = ""; typing = false; search(searchText, true) }
        }).setHeaderAction(Action.BACK).setSearchHint(if (stopListening != null) tr("Listening…") else heard.ifEmpty { tr("Where to?") }).setShowKeyboardByDefault(typing)
            .setInitialSearchText(query)
        // Our own microphone button: listens in the language of the country the car is in.
        if (CarVoice.possible(carContext)) b.setActionStrip(androidx.car.app.model.ActionStrip.Builder().addAction(
            Action.Builder().setIcon(carContext.icon(R.drawable.ic_car_mic)).setOnClickListener { ui.safe("listening") { speak() } }.build()).build())
        return if (loading && results.isEmpty() && !typing) b.setLoading(true).build() else b.setItemList(list.build()).build()
    }
}

/**
 * "Where to?", drawn by LionFlow: say it, pick one of the kept places, or go on to the keyboard. Android Auto's own search
 * page has a microphone in its field that listens in the phone's language, which an app can't change; here there is only
 * LionFlow's, which listens in the language chosen in Settings every time. While driving it listens as it opens.
 */
internal class WhereToScreen(ctx: CarContext, ui: CarUi) : ListScreen(ctx, ui) {
    private var heard = ""
    private var loading = false
    private var found: List<Place>? = null
    private var shownPlaces: List<Pair<Place, Int>> = emptyList()
    private var stopListening: (() -> Unit)? = null
    private var job: Job? = null
    private var opened = false

    override fun buttons() = listOf(
        Btn(R.drawable.ic_car_mic) { speak() },
        Btn(R.drawable.ic_car_keyboard) { hush(); screenManager.push(TripSearchScreen(carContext, ui, keyboard = true)) },
    )

    override fun shown() {
        super.shown()
        Where.warm(carContext) { changed() }
        if (opened) return
        opened = true
        // Nobody types while driving, so there it listens as it opens.
        if ((ui.guard.speed.value ?: 0f) > 1.5f && CarVoice.allowed(carContext)) speak()
    }

    override fun hidden() { hush() }

    private fun hush() { stopListening?.invoke(); stopListening = null }

    /** Listens for a place; a second tap stops it. */
    private fun speak() {
        if (stopListening != null) { hush(); changed(); return }
        if (!CarVoice.allowed(carContext)) {
            // The question comes up on the phone, so it is only asked while the car is parked.
            if (ui.guard.parked.value) CarVoice.ask(carContext) { ok -> if (ok && showing) speak() }
            else CarToast.makeText(carContext, tr("Allow the microphone for LionFlow on the phone first"), CarToast.LENGTH_LONG).show()
            return
        }
        job?.cancel(); loading = false
        stopListening = CarVoice.listen(carContext, Where.speechLanguage(carContext), { ui.log(it) }) { said ->
            stopListening = null
            val words = said.map { Spoken.place(it) }.filter { it.length >= 2 }.distinctBy { it.lowercase() }.take(3)
            if (words.isNotEmpty()) search(words)
            else CarToast.makeText(carContext, tr("Didn't catch that. Try again, or type."), CarToast.LENGTH_LONG).show()
            changed()
        }
        changed()
    }

    /** Looks for the first of [words] that there is such a place for. */
    internal fun search(words: List<String>) {
        job?.cancel()
        heard = words[0]; loading = true; found = emptyList()
        job = lifecycleScope.launch {
            for (w in words) { val r = TripSearchScreen.find(ui, w); if (r.isNotEmpty()) { heard = w; found = r; break } }
            loading = false
            changed()
        }
        changed()
    }

    override fun build(): ListModel {
        val listening = stopListening != null
        val tag = java.util.Locale.forLanguageTag(Where.speechLanguage(carContext))
        val language = tag.getDisplayLanguage(tag).replaceFirstChar { it.titlecase(tag) }
        shownPlaces = found?.map { it to R.drawable.ic_car_route } ?: TripSearchScreen.kept(carContext)
        return ListModel(
            tr("Where to?"), null,
            summary = ListModel.Summary(R.drawable.ic_car_mic, if (listening) tr("Listening…") else heard.ifEmpty { tr("Say where you want to go") }, language, key = MIC, on = listening),
            rows = if (loading) emptyList() else shownPlaces.take(20).mapIndexed { i, (p, icon) -> ListModel.Row("p$i", p.name.ifBlank { "—" }, p.detail, icon) },
            empty = tr(if (loading) "Searching…" else if (found != null) "No places found" else "No starred places yet."),
        )
    }

    override fun picked(key: String) {
        if (key == MIC) { speak(); return }
        val p = shownPlaces.getOrNull(key.removePrefix("p").toIntOrNull() ?: return)?.first ?: return
        hush()
        TripSearchScreen.go(carContext, ui, p, TripSearchScreen.Goal.PLAN)
    }

    private companion object { const val MIC = "mic" }
}
