import SproutData
import SwiftUI

/// The household dashboard, from `ui/home/HomeScreen.kt`.
///
/// It shows **every tracked baby**, not whichever one is active. The thing being
/// done on this screen is logging, and with more than one baby a global "current
/// child" set in a menu is how a feed ends up on the wrong one (BDR-0009). With a
/// single baby there is nothing to disambiguate, so that one card opens out in
/// place — the same screen, composed for the family it belongs to.
@Observable
@MainActor
final class HomeViewModel {
    var parentName: String?
    var babies: [BabySummary] = []
    var hasProfile = false
    /// The parent's own tracking, which decides whether the wellbeing tile and
    /// the You tab's two lower entries are there at all (BDR-0010).
    var tracksWellbeing = true
    var checkInPending = false
    private(set) var activeBabyId: Int64?
    /// The announcements the "New in Sprout" card offers, newest first; empty
    /// means no card (BDR-22).
    private(set) var whatsNew: [Int] = []
    /// How this parent has arranged the log grid (BDR-25). Read once and held:
    /// the store behind it is a plain key-value store, not an observable one,
    /// and this model is the only thing that writes it.
    private(set) var homeArrangement = HomeArrangement()

    /// Coarse enough for "2 h ago". The screen re-reads it on a timer rather
    /// than per frame; nothing here needs a second hand.
    var now: Int64 = Clock.millis

    private let repository: SproutRepository
    /// What *Dismiss* on the card has put away (BDR-16). Device-local, never
    /// synced, and it expires on its own when the next dose is logged.
    private let dismissals: MedicineDismissals
    /// What this parent has already read of what's new (BDR-22).
    private let whatsNewSettings: WhatsNewSettings
    /// Where ``homeArrangement`` is kept: this phone's, backed up, never synced.
    private let homeLayout: HomeLayoutSettings

    /// How far back a "last fed" can be found — the same week Android reads. It
    /// only bounds the read, so a few hours of drift over a long-lived process
    /// changes nothing anyone sees.
    private let windowStart: Int64 = Clock.millis - householdWindowMs

    init(repository: SproutRepository, settings: any DeviceLocalStore) {
        self.repository = repository
        self.dismissals = MedicineDismissals(store: settings)
        self.whatsNewSettings = WhatsNewSettings(store: settings)
        let homeLayout = HomeLayoutSettings(store: settings)
        self.homeLayout = homeLayout
        self.latestDismissals = dismissals.all()
        self.homeArrangement = homeLayout.arrangement
    }

    /// Eight observations feeding one summary.
    ///
    /// Each keeps the last value it saw, so a change to any one of them
    /// recomputes against the rest rather than blanking the screen — the
    /// equivalent of Compose's `combine` over the same flows.
    ///
    /// The repository and the window are lifted out of `self` first: the child
    /// tasks are not main-actor isolated, and reading a stored property off a
    /// `@MainActor` view model from inside one would not be allowed. The
    /// assignments still happen on the main actor, because `observe` is.
    func observeEverything() async {
        let repository = self.repository
        let windowStart = self.windowStart

        await withTaskGroup(of: Void.self) { group in
            group.addTask {
                await observe(repository.parentProfile) { [weak self] profile in
                    self?.parentName = profile?.name
                    self?.tracksWellbeing = profile?.trackWellbeing ?? true
                    self?.activeBabyId = profile?.activeBabyId
                    self?.checkInPending = Self.isCheckInPending(profile)
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.babies) { [weak self] value in
                    self?.latestBabies = value
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.householdFeedings(since: windowStart)) { [weak self] value in
                    self?.latestFeedings = value
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.householdSleeps(since: windowStart)) { [weak self] value in
                    self?.latestSleeps = value
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.householdDiapers(since: windowStart)) { [weak self] value in
                    self?.latestDiapers = value
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.ongoingSleeps) { [weak self] value in
                    self?.latestOngoing = value
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.householdMedicines) { [weak self] value in
                    self?.latestMedicines = value
                    self?.recompute()
                }
            }
            group.addTask {
                await observe(repository.householdMedicineDoses(windowStart: windowStart)) { [weak self] value in
                    self?.latestMedicineDoses = value
                    self?.recompute()
                }
            }
        }
    }

    private var latestBabies: [Baby] = []
    private var latestFeedings: [Feeding] = []
    private var latestSleeps: [Sleep] = []
    private var latestDiapers: [Diaper] = []
    private var latestOngoing: [Sleep] = []
    private var latestMedicines: [Medicine] = []
    private var latestMedicineDoses: [MedicineDose] = []
    private var latestDismissals: [String: Int64] = [:]

    private func recompute() {
        hasProfile = !latestBabies.isEmpty
        // Read again each time rather than once: this model is made at launch,
        // before onboarding has run, and finishing onboarding is what marks
        // everything seen.
        whatsNew = announcementsToShow(available: announcementIds, lastSeen: whatsNewSettings.lastSeen)
        babies = summariseHousehold(
            babies: latestBabies,
            feedings: latestFeedings,
            sleeps: latestSleeps,
            diapers: latestDiapers,
            ongoingSleeps: latestOngoing,
            medicines: latestMedicines,
            medicineDoses: latestMedicineDoses,
            dismissedMedicines: latestDismissals,
            dayStart: SproutFormat.startOfDay(now),
            now: now
        )
    }

    /// The baby the Baby tab is showing.
    ///
    /// Falls back to the first tracked baby: a selection can go stale when the
    /// baby it named is archived or deleted from another screen.
    var selectedBaby: BabySummary? {
        babies.first { $0.baby.id == activeBabyId } ?? babies.first
    }

    /// Whether today's check-in is still waiting.
    ///
    /// Through ``shouldOfferCheckIn`` rather than re-deciding it here: when it is
    /// offered is a product rule (BDR-0006) with a test on each platform, and a
    /// second copy of it on a screen is how the two quietly come apart.
    private static func isCheckInPending(_ profile: ParentProfile?) -> Bool {
        guard let profile else { return false }
        return shouldOfferCheckIn(
            trackWellbeing: profile.trackWellbeing,
            lastCheckIn: profile.lastCheckIn,
            now: Clock.millis
        )
    }

    // MARK: - The log grid, as this parent arranged it (BDR-25)

    /// What the grid draws, on the dashboard and on each baby's tab alike.
    /// Wellbeing follows its own master switch (BDR-0006) whatever was stored.
    var homeTiles: HomeTiles {
        arrangeTiles(
            defaults: homeTileIds,
            storedOrder: homeArrangement.order,
            hidden: homeArrangement.hidden,
            tracksWellbeing: tracksWellbeing
        )
    }

    /// What *Customise home* lists, in order: every tile, wellbeing only while
    /// it is tracked.
    var customisableTiles: [String] {
        listedTiles(defaults: homeTileIds, storedOrder: homeArrangement.order, tracksWellbeing: tracksWellbeing)
    }

    /// *Move up* (-1) or *Move down* (+1) in *Customise home*.
    func move(tile id: String, by offset: Int) {
        storeTileOrder(
            moveTile(
                defaults: homeTileIds,
                storedOrder: homeArrangement.order,
                id: id,
                by: offset,
                tracksWellbeing: tracksWellbeing
            )
        )
    }

    /// A drag in *Customise home*, in the offsets of ``customisableTiles``.
    func moveTiles(fromOffsets source: IndexSet, toOffset destination: Int) {
        var listed = customisableTiles
        listed.move(fromOffsets: source, toOffset: destination)
        storeTileOrder(reorderTiles(defaults: homeTileIds, storedOrder: homeArrangement.order, listed: listed))
    }

    /// Shows a tile on the grid, or puts it behind *More*. Only ever the
    /// parent's act: nothing in the app hides a log on its own.
    func setTile(_ id: String, shown: Bool) {
        homeLayout.setShown(id, shown)
        homeArrangement = homeLayout.arrangement
    }

    /// Back to the default order; what is hidden stays hidden.
    func restoreDefaultTileOrder() {
        homeLayout.restoreDefaultOrder()
        homeArrangement = homeLayout.arrangement
    }

    private func storeTileOrder(_ order: [String]) {
        homeLayout.setOrder(order)
        homeArrangement = homeLayout.arrangement
    }

    /// Read or put away: either way, the card has done its job (BDR-22).
    func markWhatsNewSeen() {
        whatsNewSettings.markAllSeen()
        whatsNew = announcementsToShow(available: announcementIds, lastSeen: whatsNewSettings.lastSeen)
    }

    /// "Not today": put the check-in away until tomorrow, saving nothing.
    func dismissCheckIn() {
        try? repository.updateParentLastCheckIn(Clock.millis)
    }

    /// Start a feed on the baby whose card was tapped.
    ///
    /// The selection is set first and the timer started after, because every
    /// write resolves the active baby as it inserts — a feed started from a card
    /// has to land on that card's baby, not on whoever was selected before.
    func startFeed(for baby: Baby, on side: BreastSide) {
        select(baby)
        NursingSessionStore.shared.startIfIdle(
            NursingSession(
                sessionStart: Clock.millis,
                currentSide: side,
                segmentStart: Clock.millis,
                babyUid: baby.uid
            )
        )
    }

    /// Back to a running feed. Its baby is selected on the way, so the screen
    /// that opens shows the history — and the timer — of the baby being fed.
    func selectBaby(of session: NursingSession) {
        guard let baby = babies.first(where: { $0.baby.uid == session.babyUid })?.baby else { return }
        select(baby)
    }

    /// A feed left running across the update to one-feed-per-baby has no baby
    /// recorded; it is the selected baby's, as it would have been saved
    /// (BDR-23). Does nothing on every later launch.
    func adoptUnnamedFeed() {
        NursingSessionStore.shared.adoptUnnamed(activeBabyUid: try? repository.activeBabyUidNow())
    }

    func tick() {
        now = Clock.millis
        recompute()
    }

    /// Logs a dose of `medicine` as given now, straight from the dashboard, and
    /// moves its reminder on.
    ///
    /// The same write the as-needed screen makes, offered a screen earlier: the
    /// dashboard is where a parent already is when the wait runs out, and a dose
    /// given but not logged is the failure the feature exists to prevent
    /// (BDR-15, BDR-16).
    /// The reminder is not re-armed here, and deliberately: on iOS the whole
    /// schedule is rebuilt when the app goes to the background and again when it
    /// comes back (ADR-0019, `SproutApp`), which brackets every write there is.
    /// A second, per-write hook would be a second answer to the same question.
    func giveDose(of watch: MedicineWatch) {
        try? repository.giveMedicineDose(watch.medicine, at: Clock.millis)
    }

    /// Puts a medicine away until it is next given (BDR-16).
    ///
    /// The dose it was dismissed against is what is stored, so this expires on
    /// its own: the line comes back the moment there is a newer dose to count
    /// from. Nothing is written to the baby's record — a dismissal is about a
    /// parent having read a screen, and the other phone's parent has not.
    func dismiss(_ watch: MedicineWatch) {
        guard let lastDoseAt = watch.readiness.lastDoseAt else { return }
        latestDismissals = dismissals.dismiss(uid: watch.medicine.uid, at: lastDoseAt)
        recompute()
    }

    /// Close a sleep that was logged as still running.
    func wakeUp(_ sleep: Sleep) {
        var updated = sleep
        updated.endTime = Clock.millis
        try? repository.updateSleep(updated)
    }

    /// Selecting a baby before acting is deliberate, not incidental: every write
    /// resolves the active baby as it inserts, so a card's button has to know
    /// the write will land on the baby that was tapped.
    func select(_ baby: Baby) {
        guard let id = baby.id else { return }
        try? repository.setActiveBaby(id: id)
    }
}

/// The household dashboard.
struct HomeScreen: View {
    let model: HomeViewModel
    let onOpen: (LogDestination) -> Void

    /// What the open sheet lists. Held here rather than read from the model,
    /// because opening the sheet marks the announcements seen and empties that.
    @State private var whatsNewSheet: [Int]?
    /// Where *Show me* goes, once the sheet has finished closing: a push
    /// started while it is still on its way down is dropped.
    @State private var pendingDestination: LogDestination?
    /// The dashboard's own help (BDR-26). Held here rather than through
    /// `helpButton(_:)`, so the **?** can sit last in the same toolbar as the
    /// two buttons already in this corner.
    @State private var showingHelp = false

    /// Every feed running on this phone, at most one per baby (BDR-23).
    private var sessions: [NursingSession] { NursingSessionStore.shared.sessions }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.regular) {
                if !model.hasProfile {
                    NoBabyYet { onOpen(.profile) }
                } else {
                    if let parent = model.parentName, !parent.isEmpty {
                        Text(
                            Str.t(
                                "home_greeting",
                                SproutFormat.greeting(at: model.now).text,
                                parent
                            )
                        )
                        .font(.headline)
                        .foregroundStyle(SproutColor.primary)
                    }

                    // A feed on the timer, wherever it was started from — one
                    // row per baby feeding, each with its name, because twins
                    // feeding together are two timers (BDR-23). The shared
                    // store rather than a copy, so a row goes the moment its
                    // feed is saved, wherever it was saved from.
                    ForEach(sessions, id: \.babyUid) { session in
                        LiveNursingRow(
                            session: session,
                            name: model.babies.first { $0.baby.uid == session.babyUid }?.baby.name
                        ) {
                            model.selectBaby(of: session)
                            onOpen(.feeding)
                        }
                    }

                    // A baby asleep right now is the one thing on this screen
                    // that changes without anyone touching it.
                    if let sleeping = model.babies.first(where: { $0.ongoingSleep != nil }),
                       let sleep = sleeping.ongoingSleep {
                        LiveSleepRow(name: sleeping.baby.name, sleep: sleep, now: model.now) {
                            model.wakeUp(sleep)
                        }
                    }

                    // After what is running, before the babies: one line, put
                    // away with one tap, and never in front of anything (BDR-22).
                    if let newest = model.whatsNew.first {
                        WhatsNewCard(
                            newest: newest,
                            onOpen: {
                                whatsNewSheet = model.whatsNew
                                model.markWhatsNewSeen()
                            },
                            onDismiss: { model.markWhatsNewSeen() }
                        )
                    }

                    if let single = model.babies.count == 1 ? model.babies.first : nil {
                        // One baby: nothing to disambiguate, so the dashboard
                        // *is* the baby view and nothing is a tap further away
                        // than it used to be (BDR-0009).
                        BabyPane(
                            summary: single,
                            tiles: model.homeTiles,
                            now: model.now,
                            sessions: sessions,
                            onFeed: { model.startFeed(for: single.baby, on: $0); onOpen(.feeding) },
                            onOpen: onOpen,
                            onGiveMedicine: { model.giveDose(of: $0) },
                            onDismissMedicine: { model.dismiss($0) },
                            onShareRecord: { if let id = single.baby.id { onOpen(.report(id)) } },
                            header: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(single.baby.name)
                                        .font(.title2.weight(.bold))
                                        .foregroundStyle(SproutColor.onSurface)
                                    Text(SproutFormat.age(birthDate: single.baby.birthDate, now: model.now).text)
                                        .font(.callout)
                                        .foregroundStyle(SproutColor.onSurfaceVariant)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            }
                        )
                        if let spurt = GrowthSpurtNote(birthDate: single.baby.birthDate, now: model.now) {
                            spurt
                        }
                    } else {
                        // Two or more: a card each, and the full pane moves to
                        // the baby's own tab.
                        ForEach(model.babies) { summary in
                            BabyCardView(
                                summary: summary,
                                now: model.now,
                                sessions: sessions,
                                onOpen: { model.select(summary.baby) },
                                onFeed: { model.startFeed(for: summary.baby, on: $0); onOpen(.feeding) },
                                onGiveMedicine: { model.giveDose(of: $0) },
                                onDismissMedicine: { model.dismiss($0) },
                                // Selects the baby on the way, so the screen
                                // that opens is this card's child rather than
                                // whichever was last active — the dose the card
                                // offers already knows.
                                onOpenMedicines: {
                                    model.select(summary.baby)
                                    onOpen(.medicines)
                                },
                                feedTourTarget: summary.id == model.babies.first?.id ? .breastfeed : nil
                            )
                            if let spurt = GrowthSpurtNote(birthDate: summary.baby.birthDate, now: model.now) {
                                spurt
                            }
                        }
                    }

                    if model.checkInPending {
                        CheckInCard(
                            onCheckIn: { onOpen(.checkIn) },
                            onDismiss: { model.dismissCheckIn() }
                        )
                    }
                }
            }
            .padding(Spacing.regular)
        }
        .navigationTitle(Str.t("app_name"))
        .navigationBarTitleDisplayMode(.inline)
        // The two ways out of the dashboard that are not logs, in the same
        // corner Android puts them, and the page's help after them.
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { onOpen(.profile) } label: {
                    Image(systemName: "person.crop.circle")
                }
                .accessibilityLabel(Str.t("screen_babies"))
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button { onOpen(.settings) } label: {
                    Image(systemName: "gearshape")
                }
                .accessibilityLabel(Str.t("cd_settings"))
                // By identifier and not by label: the screenshot run repeats in
                // seven languages, and a label is a different word in each.
                .accessibilityIdentifier("home-settings")
            }
            // Last, where every other page keeps its help (BDR-26).
            ToolbarItem(placement: .topBarTrailing) {
                HelpToolbarButton(page: .home) { showingHelp = true }
            }
        }
        .sheet(isPresented: $showingHelp) {
            HelpSheet(page: .home)
        }
        .sproutStyle()
        .sheet(
            isPresented: Binding(
                get: { whatsNewSheet != nil },
                set: { if !$0 { whatsNewSheet = nil } }
            ),
            onDismiss: {
                if let destination = pendingDestination {
                    pendingDestination = nil
                    onOpen(destination)
                }
            }
        ) {
            WhatsNewSheet(ids: whatsNewSheet ?? []) { destination in
                pendingDestination = destination
                whatsNewSheet = nil
            }
        }
        // A minute is as fine as "2 h ago" needs; anything shorter spends
        // battery redrawing the same words.
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                model.tick()
            }
        }
    }
}

/// The daily check-in, waiting rather than interrupting (BDR-0006).
///
/// It sits on the dashboard instead of opening at launch, and "not today" puts
/// it away without saving anything — there is nothing to dismiss during a 3 a.m.
/// feed.
private struct CheckInCard: View {
    let onCheckIn: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.tight) {
            Text(Str.t("home_checkin_title"))
                .font(.subheadline.weight(.semibold))
            Text(Str.t("home_checkin_body"))
                .font(.callout)
                .foregroundStyle(SproutColor.onSurfaceVariant)
            HStack {
                Button(Str.t("home_checkin_action"), action: onCheckIn)
                    .buttonStyle(.borderedProminent)
                Button(Str.t("home_checkin_dismiss"), action: onDismiss)
                    .buttonStyle(.bordered)
            }
            .padding(.top, Spacing.hairline)
        }
        .padding(Spacing.regular)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(SproutColor.surface, in: RoundedRectangle(cornerRadius: Radius.card))
    }
}

/// "Léa · Feeding · Left — 12:34", from `LiveRow` in `ui/home/HomeScreen.kt`,
/// with the one tap back to it.
///
/// The clock is time at the breast, not time since the feed began: it stops
/// while a break runs, exactly as the timer's does (BDR-17). It is the one thing
/// on the dashboard with a second hand, so it ticks on its own rather than
/// making the whole summary recompute every second.
private struct LiveNursingRow: View {
    let session: NursingSession
    /// The baby being fed. Nil only when that baby is no longer here, and then
    /// the row says what it can.
    let name: String?
    let onOpen: () -> Void

    @State private var now = Clock.millis

    var body: some View {
        HStack {
            Image(systemName: session.isPaused ? "pause.circle.fill" : "drop.fill")
                .foregroundStyle(SproutColor.onPrimaryContainer)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.callout.weight(.medium))
                Text(SproutFormat.clock(millis: session.nursedMs(at: now)))
                    .font(.footnote)
                    .monospacedDigit()
            }
            Spacer()
            Button(Str.t("home_live_open"), action: onOpen)
                .font(.footnote.weight(.medium))
                .accessibilityIdentifier("home-live-nursing")
        }
        .foregroundStyle(SproutColor.onPrimaryContainer)
        .padding(Spacing.snug)
        .background(SproutColor.primaryContainer, in: RoundedRectangle(cornerRadius: Radius.control))
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                now = Clock.millis
            }
        }
    }

    private var title: String {
        guard let name else { return Str.t("home_live_nursing", session.stateLabel) }
        return Str.t("home_live_nursing_named", name, session.stateLabel)
    }
}

extension NursingSession {
    /// The breast a running feed is at, or that it is on a break. A feed on a
    /// break says so wherever it is shown, or the screen shows a side that
    /// nobody is actually feeding on.
    var stateLabel: String {
        if isPaused { return Str.t("feeding_paused") }
        return currentSide == .RIGHT ? Str.t("side_right") : Str.t("side_left")
    }
}

/// "Robin is asleep — 40 min", with the one tap that ends it.
private struct LiveSleepRow: View {
    let name: String
    let sleep: Sleep
    let now: Int64
    let onWake: () -> Void

    var body: some View {
        HStack {
            Image(systemName: "moon.zzz.fill")
                .foregroundStyle(SproutColor.onPrimaryContainer)
            VStack(alignment: .leading, spacing: 2) {
                Text(Str.t("home_live_asleep", name))
                    .font(.callout.weight(.medium))
                Text(SproutFormat.duration(millis: now - sleep.startTime).text)
                    .font(.footnote)
            }
            Spacer()
            Button(Str.t("sleep_woke_up"), action: onWake)
                .font(.footnote.weight(.medium))
        }
        .foregroundStyle(SproutColor.onPrimaryContainer)
        .padding(Spacing.snug)
        .background(SproutColor.primaryContainer, in: RoundedRectangle(cornerRadius: Radius.control))
    }
}

/// Before onboarding has run.
///
/// With a way in, not just a sentence: an empty dashboard that only *describes*
/// what is missing leaves the one thing to do on this screen somewhere else.
private struct NoBabyYet: View {
    let onSetUp: () -> Void

    var body: some View {
        VStack(spacing: Spacing.snug) {
            Text(Str.t("home_welcome_no_profile"))
                .font(.title2.weight(.semibold))
            Text(Str.t("home_setup_prompt"))
                .font(.callout)
                .foregroundStyle(SproutColor.onSurfaceVariant)
                .multilineTextAlignment(.center)
            Button(Str.t("screen_babies"), action: onSetUp)
                .buttonStyle(.borderedProminent)
                .padding(.top, Spacing.tight)
        }
        .frame(maxWidth: .infinity)
        .padding(Spacing.section)
    }
}
