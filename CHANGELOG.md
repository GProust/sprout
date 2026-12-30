# Changelog

All notable changes to Sprout are documented here. This project follows
[Semantic Versioning](https://semver.org/) for `versionName`.

## [Unreleased]

- 👶 **Nothing you log goes missing after switching babies.** If the baby you had
  selected was archived or deleted, on this phone or the other one, what you
  logged next could be dropped without a word. Sprout now moves to a baby who is
  there before saving.
- 📅 **The date you pick is the date you get (Android).** Just after midnight, the
  date picker could move an entry to the day before.
- 📏 **52,5 cm is 52,5 cm (Android).** A length or head measurement typed with a
  comma was read as ten times bigger. If a growth curve has a point far off the
  chart, that's where it came from: delete it and enter it again.
- 💊 **Long waits between doses are kept.** A medicine with more than 24 hours
  between doses could read as ready to give a day after the last one. The wait on
  screen and its reminder now count the whole of it.
- 🔔 **Reminders follow what the other phone did.** A feed or a dose that arrives
  from your household's other phone now moves the reminder on this one, reminders
  come back after you restore a baby, and one that's out of date no longer goes
  off for a baby you've archived.
- 📷 **Join a household by scanning a QR code.** When you're together, one phone
  shows a code and the other scans it from Sprout's sharing page. The key to your
  baby's record goes straight from one screen to the other phone, not through a
  messaging app. On Android your camera app takes the one photo, so Sprout still
  asks for no camera permission, and the photo is deleted once read.
- 🔑 **Invitation files are locked.** When you're apart, Sprout shows you a code
  along with the file. Send the file one way and give the code another, by phone
  or text message, and nobody who comes across the file alone can use it. Both
  phones need this version of Sprout.
- 🔐 **Your phone checks it's you before inviting anyone.** Showing the code or
  sending an invitation file now asks for your fingerprint, your face or your
  phone's own code.
- 🤝 **Joining a household asks first.** Opening an invitation used to be enough to
  change who this phone shares with. Now you see who it's from and the code to
  compare, and nothing happens until you accept.
- 🗂️ **"Only from now on" means it.** If you chose not to bring in the other
  phone's earlier entries, they could still arrive the second time you shared.
  Your answer is now kept.
- 😴 **Today's sleep starts at midnight.** A night that began yesterday was counted
  whole in today's total on the dashboard.
- 🔒 **Brought up to date underneath.** Several of the libraries Sprout is built
  on, and the tools that build it, have moved to newer releases. Nothing looks or
  works differently, and Sprout still asks for no internet access.

## [1.15.0] — 2026-10-22

- 👶👶 **Twins can feed together.** Each baby can now have a breastfeed running
  at the same time — one at each breast is timed as two feeds, side by side.
  Start Noah's feed from his card while Léa's is running and the timer offers the
  breast that's free; pause, switch or save one and the other carries on.
- 🏷️ **Every running feed says whose it is.** The dashboard shows one live row
  per feed with the baby's name on it, a baby who is feeding shows *Feeding* and
  the clock on their own card instead of the start buttons, and the widget shows
  both clocks under their names.
- 👶 **A feed is saved to the baby it was started for — always.** Starting one
  twin's feed and then tapping the other's card used to open the first feed
  again, and saving it could file it under the wrong baby without a word. Each
  baby now has its own timer, so that can't happen. A feed you had running when
  you updated carries on, on the baby who was selected.
- ⏱️ **A running feed on the lock screen.** Turn it on in Settings and a
  breastfeed you're timing shows in the notifications — on iPhone, on the lock
  screen and in the Dynamic Island — with the time at the breast ticking and
  buttons to **Pause**, **Switch side** and **Stop & save**, without unlocking
  the phone. On a break it offers **Resume left** and **Resume right**, and the
  clock stands still, just like the timer.
- 🤝 **The same feed, wherever you tap.** A button on the lock screen does exactly
  what the same button on the timer does: tapping *Pause* twice doesn't restart
  the break, and *Stop & save* twice saves one feed. Twins feeding together get
  one each.
- 🔒 **Nothing about your baby on a locked screen.** It reads *Feeding · Left*, or
  *Feed 1* and *Feed 2* with twins. Android shows your baby's name only if your
  phone is set to show all notification content; on iPhone it never does. Nothing
  is sent anywhere to show it, and swiping it away doesn't stop the feed.
- 🏠 **Arrange the home screen your way.** Settings → **Customise home** lists
  every log on the dashboard: move the ones you use most to the top, and switch
  off the ones you never use. Nothing is lost — a log you switch off waits under
  a **More** tile at the end of the grid, keeps sharing with your household's
  phones, and still counts in Trends and in the record for your doctor. Nothing
  changes until you change it, and **Restore the default order** puts it back.
  Each row also moves with TalkBack or VoiceOver, no dragging needed.
- ❓ **Help on every page, when you want it.** A small **?** at the top of each
  screen opens a few lines about that page: what it's for, how to use it, and
  the things that surprise people — why the timer stops during a burp, what
  *No set gap* means on a medicine, why a taste counts as an offer, and what
  goes to the other phones in your household and what never leaves yours. It
  only opens when you tap it, it's in your language, and it explains the app,
  never your baby.
- 🧭 **A short tour, right after you set up.** When onboarding is done, a few
  cards point out where things are: the tiles for logging a feed, a sleep or a
  nappy, starting a breastfeed and where its timer then shows, the tabs along
  the bottom, and Settings, where sharing with the other parent's phone lives.
  *Skip tour* is on every card — so are Back and a tap outside — and once it's
  finished or skipped it never comes back on its own; **Settings → Replay the
  tour** shows it again whenever you like. It stays out of the way: it doesn't
  start if you opened Sprout from the widget or a shared file, and it steps
  aside the moment you tap something or start a feed. Each card says in words
  where to look, so it works with TalkBack and VoiceOver too. If you already use
  Sprout, nothing changes.

## [1.14.0] — 2026-10-20

- 🥕 **A page for first foods.** Logging a solid meal now lets you list what was
  in it, and the new **First foods** tile gathers every food your baby has met:
  how many times it's been offered, the first time and the last, and how many of
  those were just a taste and how many a real serving. Open a food to see each
  meal it was part of, and tap one to correct it.
- 👍 **How it went, if you noticed.** Each food on a meal can say *Liked it*,
  *Not sure* or *Refused* — or nothing at all, which is fine. A food refused
  three times and liked on the fourth is exactly what the count is there to
  show, so it's shown plainly: no colours, no warnings, no target number of
  tries.
- 🔎 **A list to search, in your language.** Vegetables, fruit, meat and fish
  come ready to pick — search as you type (accents optional) or browse a shelf. A
  carrot logged on a phone in French shows as a carrot on a phone in English,
  and counts as the same food. The list is just names: no ages, no order, no
  "try this next" — when and what is yours and your doctor's to decide.
- ✍️ **And anything else, in your words.** A ratatouille, a cheese, grandma's
  soup: type it once and it's one tap away from then on, for every baby in the
  household. The meal's weight stays where it was, and optional.
- 🧹 **Put a food right after the fact.** Typed "carottes" by hand before you
  found the carrot in the list? Tap **Correct** on that food and pick what it
  was: every meal that named it follows, and the two lines become one — tastes,
  servings and how it went kept as they were. Searching for "carottes" now also
  offers the carrot from the list first.
- 🛡️ **Allergies, as you come to know them.** Note what your baby is allergic
  to — a food from the list, or anything in your own words (cow's milk protein,
  egg, a medicine) — with the day you noticed it, whether a doctor confirmed it,
  and what you saw. It's marked on that food on the First foods page and when you
  add it to a meal, without ever getting in the way of logging. Both phones keep
  it, even if you only started sharing later.
- 📄 **Share the allergy list on its own.** One tap gives a one-page PDF — your
  baby's name, each allergy and what you noted — for a nursery, a childminder or
  a grandparent, without the rest of the record. The record for your doctor now
  starts with the allergies too. Sprout doesn't diagnose anything: if you think
  your baby reacted to something, ask a doctor.
- 🩺 **First foods in the record for your doctor.** The PDF now lists each food
  offered in the period — when it was first offered, how many times since,
  tastes and servings, and how it went where you noted it — and the spreadsheet
  has a **Foods** sheet with one row per food per meal. Just the counts, no
  comment on them; switch it off on the export screen if you'd rather leave it
  out.
- 🤝 **Shared like every other feed.** If your household's phones share, the
  foods go with each meal — the ones you added yourself included, which then
  turn up in the other phone's suggestions too. Correct a meal on one phone and
  the other follows. Both phones need this version: an older one will ask to be
  updated rather than read the meals half-way.
- 🔁 **Correcting a feed no longer shows up twice on the other phone.** Editing a
  feed used to reach your partner's phone as a new feed beside the old one; it
  now arrives as the correction it is.
- 🧹 **Room around the dots.** Details that ran together — *Breast·Left*,
  *Left 9m·Right 4m·Total 13m* — now have a space on each side of the dot, in
  the histories, on the widget and in the doctor's report.
- 📣 **What's new, said once.** After an update that brings something new, a
  small card on the dashboard says so: tap it to read what changed, or put it
  away with the cross. It never stands in front of anything, it doesn't come
  back once read, and a fresh install doesn't get one. This time, it's about
  First foods.
- 👶 **A twin's feed stays theirs.** With two babies, starting a breastfeed from
  one baby's card and then tapping the other's could save the first baby's feed
  under the second, without a word. A timed feed now remembers who it was
  started for, and is saved to them whichever baby is selected when you tap
  *Save*.

## [1.13.0] — 2026-09-25

- 🔗 **Two feeds that were really one can be joined.** If you stopped and saved
  after the first side and started the second a few minutes later, the feeding
  history now offers a small **Join with previous** on the second of the two.
  It asks first — naming both feeds and showing the one they'll become — and
  then keeps the minutes in between as a break, exactly as if you'd pressed
  *Pause* at the time. Your feed count, the time between feeds and the reminder
  go back to counting one feed; the time at the breast doesn't change, because
  the break was never feeding.
- 🤫 **It stays out of the way.** It's only offered between two breastfeeds less
  than half an hour apart with nothing else logged between them, and it's never
  suggested: no banner, no "these look like one feed", and nothing is ever
  joined on its own. Whether two feeds were one is yours to say.

## [1.12.0] — 2026-09-20

- ⏸️ **A feed can stop for a burp and carry on.** The breastfeeding timer now has
  a **Pause** button, for the winding between the sides, the nappy halfway
  through, the doorbell. The feed stays open and keeps its start time — you come
  back to the same feed rather than saving one and starting another — and when
  you're ready, **Resume left** or **Resume right** picks up wherever you're
  actually carrying on.
- ⏱️ **The break doesn't count as feeding.** While it's paused the clock at the
  breast stops and the break runs its own, so the minutes spent burping never
  turn into minutes at the breast. It's shown rather than hidden: in the
  session's list where it happened, and on the finished feed as *Paused 5m*
  beside the totals. Your statistics and the doctor's record already counted the
  time on each side rather than the whole span, so those numbers don't move.
- 🤫 **And it never nags.** No maximum, no "are you still feeding?", nothing that
  stops a session on its own. If you doze off with a break running, the feed you
  save is still the time you actually fed.
- 💧 **A medicine can be measured, not just counted.** Some leaflets don't give a
  gap between doses at all — they give a number of times a day and a total
  amount, like a teething gel at up to six applications and no more than 1.5 cm
  in twenty-four hours. An as-needed medicine can now carry how much one dose
  uses, in your own unit, and how much is allowed in a day; the wait turns red
  when either the count **or** the amount is used up, and says which.
- 🕒 **"No set gap" is now something you can save.** Leave the minimum wait empty
  and Sprout stops asking you to invent one — the medicine is held by its daily
  limits alone, and the screen says so instead of counting down a wait nobody
  gave you. Each dose keeps the amount it used, and you can correct it later if
  you only used half.
- 🩺 **The doctor's record now includes them.** The PDF gains a section listing
  the as-needed medicines given over the period, with the limits you entered
  beside them and every dose with its time and amount; the workbook gains a
  *Medicines* sheet with the same rows. As with everything else in that
  document, it reports the figures and draws no conclusion from them.

## [1.11.0] — 2026-09-16

- 📱 **Automatic sharing can now reach an iPhone.** Sprout's second app is being
  built, and two phones only find each other if they are looking for the same
  thing. The way a phone announces its household over Bluetooth has changed to
  one an iPhone can also send and see, and the hand-over itself moved to a
  channel both can open. Nothing about the feature changes for you: the same
  few seconds of looking when you open the app, the same *Sync now*, the same
  encrypted record, and still no internet permission.
- 🔒 **Less goes on the air than before.** The value your phones broadcast to
  recognise each other already changed by itself every half hour; the fixed
  marker that used to go out beside it — readable by anyone nearby as "a Sprout
  is here" — is being retired. This version still sends it so that a phone on
  the previous version can find yours, and the next one won't send it at all.

- 💊 **Medicine you give when it's needed, and the wait before the next dose.**
  A new *As needed* page on your baby's dashboard, for the medicines that aren't
  on a schedule — paracetamol at three in the morning rather than vitamin D every
  breakfast. Set one up with the wait you were told to keep between doses (six
  hours at least, eight usually, say), tap **Give a dose** when you give one, and
  the card answers the only question that matters at that hour: **red** while
  it's too soon and how long is left, **amber** once it's allowed but sooner than
  ideal, **green** once the full wait has passed. You can add a daily maximum too,
  and Sprout will hold the light at red while the day's allowance is spent. The
  doses share with your household's other phones like everything else, so the
  parent who's awake can see what the parent who's asleep already gave — and you
  can be reminded when the wait is over, if you ask for it.
- 💊 **Every number is yours.** Sprout ships no list of medicines, no doses and no
  intervals: you type in what your prescriber or the leaflet told you, and the
  colours are the app counting the hours back to *your* figures. It never warns,
  never advises, and never stops you logging a dose — it's a record, not a
  second opinion.
- ⏱️ **A running wait now shows on the home page.** If a medicine can't be given
  yet — or has just come round again — it's one line under the feed buttons: the
  name in its colour, how long is left if there's any, and **Give** and
  **Dismiss** beside it. Dismiss puts it away until you next give that medicine.
  It's there only when something is actually in play: a household in the middle of
  nothing has exactly the home page it had before.
- 🔔 **You can log a dose from the reminder itself.** The "you can give it again"
  notification now carries **Give a dose** and **Dismiss**. Tapping the first
  records the dose at the moment you tapped it and moves the next reminder along
  — no unlocking, no opening the app, no hunting for the screen at three in the
  morning. A dose given and not written down is the thing this whole feature is
  trying to prevent.
- 🛡️ **A file that isn't a Sprout file can no longer close the app.** Sprout
  offers itself for almost any file you tap, because an invitation arriving
  through a messaging app carries nothing else to recognise it by — so a
  deliberately malformed file could be handed to it by any app on the phone, and
  one particular shape of nonsense would stop Sprout instead of being refused.
  It now checks that a file is a plausible size and shape before reading it, and
  says it is not a Sprout file, which is all it ever was.

## [1.10.1] — 2026-09-08

- 🩺 **The doctor's record is reachable again if you track one baby.** The share
  action shipped in 1.10.0 sat on the baby's own tab — which a family with a
  single child never sees, because with nothing to choose between, the dashboard
  *is* that page. It has moved onto the page itself, under the totals beside
  "See the statistics", so it is in the same place whether you are tracking one
  baby or three.

## [1.10.0] — 2026-09-08

- 🩺 **A record you can hand to a doctor.** The share button on your baby's page
  now makes two files out of what you have already logged: a **PDF report** to
  print or pass across the desk, and a **spreadsheet** with one sheet for each
  kind of entry, for whoever wants the rows. Pick the period — the last 7, 30 or
  90 days, everything since the birth, or two dates of your own — and Sprout
  totals the feeds, the sleep and the nappies day by day, draws the week's shape
  as charts, plots weight, length and head circumference against the WHO curves,
  and lays the treatments out as a timeline over the same dates. It says what was
  logged and stops there: there is no verdict in it anywhere, and the page says
  as much.
- 🔒 **Both files are made on your phone**, and go nowhere until you choose where
  to send them. Sprout still has no internet permission and still cannot make a
  network request of its own. Your notes stay out of the file unless you switch
  them on, and your own check-ins and pumping log are never in it — they are
  yours, not your baby's.
- 📏 **The growth curves can be read against one reference.** The report offers
  the same both / girls / boys choice the Statistics screen has, so a doctor gets
  a single centile instead of a span if you want one. It applies to that one file
  and is then forgotten: Sprout still never asks your baby's sex, and still
  stores none.
- 🔐 **Lock the report with a password.** The share screen can now put the PDF
  and the spreadsheet into a single zip encrypted with **AES-256**, using a
  password you choose — for when the file is going to sit in a message thread or
  an inbox rather than being handed over in person. Sprout keeps no copy of the
  password: give it to the doctor by phone or face to face, not in the same
  message as the file, and know that nobody can open the file for you if you
  forget it. The screen says which tools open it before you make it — 7-Zip,
  WinZip, Keka and most Android file managers do; the unzip built into Windows
  and macOS does not.
- 😴 **A sleep can say where it happened, and how they were lying.** Logging a
  nap now offers two optional rows of chips — their own bed, the bedside cot,
  your bed, on a parent, at the breast, or somewhere else you name yourself;
  on their back, on their side, on their tummy. Both are entirely optional and
  tapping the chosen chip again clears it, so a nap is still two taps if that
  is all you want it to be. What you pick shows on the entry alongside the
  times.
- 📊 **The sleep statistics show how those nights divide up.** Under the sleep
  chart, two new breakdowns say how much of the period was slept in each place
  and in each position — how many sleeps, how long they came to, and a bar for
  the share. Sleeps you didn't say anything about are the last line rather
  than being left out, so the shares are shares of *all* the sleep on the card.
  Nothing appears until you have recorded something, and Sprout offers no
  opinion on any of it: it is your record, not a report card.
- 🩺 **The record you hand to a doctor carries them too.** The PDF report now
  prints where the sleeps happened and how your baby was lying underneath the
  sleep chart — each one with the time it came to and how many sleeps it was,
  and the sleeps you noted nothing for still counted, so nothing reads as more
  certain than it is. The spreadsheet carries both on its sleep sheet, so
  nothing you logged is left out of the copy you hand over.

## [1.9.0] — 2026-09-07

- 🤱 **One breastfeed is logged once.** Starting a feed, leaving the app and
  coming back through the widget could leave a second copy of the timer behind
  the screen you landed on — so stopping the feed and then going back a screen
  put you in front of the very same feed, still running, ready to be saved
  again. Sprout now keeps a single running feed that every place showing it —
  the feeding screen, the dashboard card, the widget — sees end at the same
  moment, and the timer can only be saved by whoever stops it first.
- 💊 **Finished treatments step out of the way.** The treatments list now keeps
  the courses that are still running at the top, under **Active**, and gathers
  the ones that are over below them under **Past**, greyed out and with the day
  they ended. Nothing is hidden — a past course still opens with a tap, and
  still shows everything it did before.
- 📱 **Moving to a new phone keeps things straight.** Sprout now says exactly
  what belongs in an Android backup and in the copy made when you set up a new
  handset: your record and your settings come with you, while the identifier
  this phone uses inside your household stays behind. Restore onto a new phone
  and pass the old one on, and the two are now told apart properly — before,
  your household could see one phone where there were two, and "remove this
  phone" could take out the wrong one.
- 🔑 **A new phone says it is unpaired, and means it.** Your household's sharing
  key is locked to the handset and cannot come across, so a restored phone was
  quietly left half-paired: it could not sync, and the next invitation it
  accepted would have skipped the question about what to do with both phones'
  histories. It now starts genuinely fresh and asks properly.
- 🧹 **The widget troubleshooting screen is gone.** It existed to chase one
  bug in the home-screen widget — the one that used to leave it stuck on a
  loading spinner — and that bug has been fixed for several releases now.
  Settings is one section shorter, and your phone writes one less file every
  time the widget refreshes. If the widget ever *can't* draw, it still says so
  on your home screen rather than sitting there silently.
- 💚 **A way to support Sprout, for anyone who wants one.** Settings now ends
  with two links — GitHub Sponsors and Buy Me a Coffee. That is the whole of it:
  there is no prompt, no reminder and no dialog, and **nothing in the app is
  behind them.** Every feature is here for someone who never gives a penny, and
  it will stay that way. Both links open in your browser; Sprout still has no
  internet permission and still cannot make a network request of its own.

## [1.8.0] — 2026-09-05

- 🏠 **Home is now the whole household.** Instead of showing whichever baby was
  selected in a menu, the dashboard gives every baby you track a card of their
  own — how long since the last feed, the last sleep and the last change, and
  their own buttons. With twins that means a feed can no longer land on the
  wrong child because the menu at the top was set to the other one. If you track
  one baby, nothing gets further away: the card simply opens out into the full
  screen, where it always was.
- 🤱 **Start a feed from the dashboard.** One tap, on the breast you did not
  start on last time — Sprout already worked that out for the widget, and now
  says it where you are looking. The other side is right beside it, because it
  is a reminder and not a rule.
- ⏱️ **A running feed or sleep now says so.** If you started a breastfeed and
  came back later, the timer is on the dashboard where you left it instead of
  only on the home-screen widget. A baby who is still asleep is on there too.
- 😴 **A sleep you left open can be closed.** Logging a nap as "still asleep"
  used to be a one-way door: the only way out was to delete it and type it in
  again, and until you did, it went on adding to the day's total by itself.
  There is now a **Woke up** button on the entry, and on the dashboard.
- 🧭 **A simpler bottom bar.** Four places rather than four of the things you
  log: your household, the baby you picked, your trends, and you. Pumping, your
  wellbeing and the daily check-in finally sit together, and everything there is
  to log — medication included, which never used to fit — is a tile on the
  dashboard.

## [1.7.1] — 2026-08-30

- 🧰 **Housekeeping only — nothing in the app itself has changed.** The tools
  and libraries Sprout is built on moved up a version: the Android Gradle
  plugin to 9.3.2, Gradle to 9.7.1 and Jetpack Navigation to 2.10.0. Keeping
  those current is what makes the next fix that *is* visible a small step
  rather than a big one.

## [1.7.0] — 2026-08-16

- 📊 **Statistics.** A new screen, one tap from the dashboard, showing what the
  last 7, 30 or 90 days actually added up to: feeds a day and how much of each
  kind — time at the breast, millilitres of bottle, grams of solids — hours
  asleep and how many times your baby settled, and how many changes were wet and
  how many were dirty. Each with a bar per day, so a week has a shape, and a
  daily average that leaves today out of it while today is still being lived —
  and that never counts days from before your baby was born.
- 📈 **Growth against the WHO curves.** Weight, length and head circumference
  are drawn over the World Health Organization's child growth standards, with
  the latest measurement placed in the band — so "are we in the normal range?"
  has an answer without a chart to hunt for. Sprout still never asks your baby's
  sex, so it reads both references and tells you the span; one measurement means
  little on its own, and the screen says so. You can also choose to look at just
  the girls' or just the boys' curve — that only changes what is on screen,
  nothing is remembered. Tap a measurement to read its percentile.
- 👆 **Tap a day to see what it was made of** — the feeds with their times and
  amounts, the sleeps with how much of a night fell on that day, and the changes
  with the colour of each stool. One tap opens the same day in all three cards.
- ↔️ **Slide back through time.** Drag any chart sideways, or use the arrows, to
  walk the whole window into the past — as far back as the day your baby was
  born, and no further.
- 🍽️ **Pick what the feeding chart draws** — number of feeds, time at the breast,
  millilitres of bottle or grams of solids. Four different units, so they take
  turns rather than crowd one chart.
- 🧷 **Wet and dirty, on the same bar.** Each day's changes are split into urine,
  both, and stool, in colours picked to stay distinguishable for colour-blind
  readers.
- 🥄 **Solids can now be weighed.** A purée or a bowl of porridge takes a
  quantity in grams, the way a bottle takes millilitres — and it is optional,
  because most of them are given nowhere near a scale.

## [1.6.3] — 2026-08-16

- 📄 Fixed **Sprout still not being offered for a `.sprout` file** sent through
  WhatsApp. The previous attempt matched the file's name, which sounds right
  and never works: a messaging app hands the file over under an internal
  address with no name in it at all, so there was nothing to match. Tapping an
  invitation now offers Sprout, wherever it was sent from.

## [1.6.2] — 2026-08-16

- 📶 Fixed **two phones of the same household never finding each other** over
  Bluetooth, even side by side with both apps open. Sprout was listening for
  the wrong part of what the other phone broadcasts, so the search could not
  have matched anything, ever — "nobody nearby" was the only possible answer.
  Two smaller things that hid it are fixed with it: a search the radio refuses
  to start now says so instead of reporting an empty room, and two phones that
  meet either side of a half-hour boundary recognise each other rather than
  missing by minutes. Pairing the phones in Android's Bluetooth settings was
  never needed and makes no difference.
- 📄 **Sprout files sent through WhatsApp, Gmail or Drive can now be opened.**
  An invitation keeps its meaning when Sprout hands it over, but a messaging
  app stores what it was given and passes it back as an anonymous file — so
  Sprout wasn't offered when you tapped it, which is exactly where invitations
  travel. Tapping a `.sprout` file now opens Sprout, and so does sharing one to
  it from another app.

## [1.6.1] — 2026-08-16

- 📟 Fixed **tapping the widget opening Household sharing instead of Feeding**,
  usually with a "nothing was merged" message on top. The widget asked for a
  screen using the same kind of intent Sprout uses to open an invitation or a
  replica, so a tap could be read as a file to merge — and a file the app had
  been handed earlier stayed pending, ready to reappear the next time the app
  was reopened or the screen rotated. The widget now asks in a way that cannot
  be mistaken for a file, and a file is only ever opened once.

## [1.6.0] — 2026-08-16

- 🏠 **You can share a baby's record with the people looking after them.**
  Usually the other parent, sometimes a grandparent too — and still with no
  account, no server and nothing stored anywhere but your phones. One of you
  sends an **invitation file** through whatever you already use to send each
  other things; from then on either phone can send the other its entries, and
  both sides end up with everything. Nothing is overwritten and nothing is
  duplicated: entries added on both phones simply come together, the most
  recent version of a changed entry wins, and a deletion travels like anything
  else. The first exchange asks the one question that can't be guessed —
  whether to keep both histories or to start sharing from the day you paired.
  Your own **check-ins never leave your phone**, whatever you share; expressed
  milk does, unless you'd rather keep the stash to yourself. The Sharing screen
  lists the phones you've heard from and can **remove one**, which changes the
  household's key — everyone who stays needs a new invitation, which is the
  honest version of taking access away.
- 📶 **When you're in the same room, it can happen on its own.** Turn on *Sync
  when you're together* and, whenever you open Sprout, it looks for the
  household's phones over Bluetooth for a few seconds and exchanges with
  whoever is there. It never runs in the background, never searches while the
  app is away, and never asks for your location — it only ever recognises a
  phone that already has your household's key. Sending a file still works from
  anywhere, and is what phones on Android 11 or older keep using.
- 💚 **The daily check-in is now a choice from the first launch.** The setup
  step that asks what to call you also asks whether you'd like it: a card on
  your dashboard for how you're doing, never a notification. Turn it down and
  Sprout never offers it — no card, no wellbeing shortcut — instead of showing
  it until you find the switch in Settings, where it stays if you change your
  mind. The next step still asks about giving birth and breastfeeding, since
  those also shape the wellbeing entries you add yourself.

## [1.5.0] — 2026-08-15

- 🥛 **Expressed milk now has a place of its own.** Pumping gets its own screen
  from the dashboard's log list: the amount, the time (with the date, since it
  usually gets entered once the bottle is already away), optionally the side,
  and where the milk went — fridge, freezer, room temperature, or straight to
  the baby. Above the history sits the **milk stash**: how much is actually
  available in each place, leaving out what has been used and anything kept
  past the usual 4 hours / 4 days / 6 months guidance, so the number is what
  can be given today. Each batch carries its own keep-by date and can be
  **marked used in one tap**, with an undo. The stash belongs to the parent
  rather than to a baby — with twins it feeds either of them.
- 📟 A bottle no longer hides which breast comes next. When the last feed is a
  bottle or some solids, the widget adds a small line — **"Last breast: Left ·
  3 h ago"** — for any breastfeed in the past 24 hours, so the alternation
  survives a feed in between. It's the side the breastfeed *started* on, the
  one the next feed alternates away from.

## [1.4.6] — 2026-08-05

- 🌍 Fixed **choosing a language doing nothing** for installs from Play. Play
  only delivers the languages matching the device, so picking any other one
  silently fell back to the device's language — the choice was saved, the app
  just had no translation to show. Every install now carries all 7.
- 📟 The widget now shows the side the last breastfeed **started** on, not the
  one it ended on. A session that went left then right reads "Left", because
  the side you need at the next feed is the opposite of the one you began with.
- ⏱️ The widget's **"x min ago" now keeps counting**. It was written once when
  the widget was drawn and the system only refreshes widgets every half hour,
  so a feed from a quarter of an hour ago could still read "just now". It ticks
  each minute while the phone is awake, and refreshes whenever you open Sprout.

## [1.4.5] — 2026-08-05

- 📟 The widget is now **drawn by Sprout itself** instead of through the
  widget library's update mechanism, which on Play builds accepted every
  refresh and then quietly did nothing — the cause of the spinner that four
  previous attempts didn't shift. Nothing about how the widget looks changes.

## [1.4.4] — 2026-08-05

- 📟 Another go at the **widget stuck on its loading spinner** in installs from
  Play. Pinning the widget's class name in 1.4.3 wasn't it — a report showed
  the widget rendering fine on demand while the update the launcher asks for
  quietly did nothing. Release builds were stripping parts of the widget
  library they only reach indirectly; those are now kept whole.
- 🩺 Widget diagnostics gained a **"Force a refresh"** button, and now records
  what the refresh and the drawing step threw, if anything — so a failure that
  used to disappear silently ends up in the report.

## [1.4.3] — 2026-08-05

- 📟 Fixed the **widget staying on its loading spinner after an app update**,
  until the app was uninstalled and reinstalled. Release builds renamed the
  widget's class on every build, and Glance identifies a placed widget by that
  name — so after an update it no longer recognised the widget already on the
  home screen. The name is now pinned across releases.

## [1.4.2] — 2026-08-05

- 📅 Entries logged by hand can now be **put on a past date**, not just a time.
  Feeding, Sleep, Diapers and Wellbeing each gained a date field in their log
  form (starting on today), so a feed remembered the next morning lands on the
  day it actually happened. Editing an existing feed can move it to another day
  the same way, and dates in the future are no longer selectable.
- 🌙 A sleep whose wake time is **earlier than its bedtime** is now stored as
  running past midnight, instead of ending before it started.
- 🛟 Deleting an entry now **asks first**, on every screen that logs one
  (Feeding, Sleep, Diapers, Growth, Wellbeing, Treatments). The bin sits right
  next to the rest of the card and entries are gone for good — one mis-tap
  while holding a baby shouldn't cost you the log.
- 📟 The widget now covers **every kind of feed, not just breastfeeds**, and
  names the baby it belongs to — so with twins you can tell at a glance whose
  feed you're looking at. Each entry is labelled by kind (Breast, Bottle,
  Solids) and shows the one detail that kind carries: which breast it ended
  on, or how much came out of the bottle.
- 📟 Fixed the **widget never updating after it was placed**: feeds logged
  afterwards still showed "No breastfeed yet", and a breastfeeding session
  stayed on screen as "in progress" after it had ended. The widget now
  follows the data live instead of showing whatever it read when it was
  first drawn.
- 🩺 **Widget diagnostics** (Settings → Troubleshooting): tests the
  home-screen widget on the spot, shows what it did recently, and offers the
  result as text to copy or share. Added because the widget still isn't
  loading for some devices and it runs where nothing is visible — no screen,
  no error, and no practical way to read logs from a Play build.
- 📟 When the widget can't render it now **says so on the home screen**
  instead of sitting on a loading spinner for ever.

## [1.4.1] — 2026-08-04

- 📟 Fixed the **home-screen widget never loading**: it sat on its loading
  spinner instead of ever showing the last breastfeed. Release builds were
  shrinking away the layouts Glance inflates to draw the widget.

## [1.4.0] — 2026-08-04

- 💚 The **daily wellbeing check-in no longer opens at launch**. It waits as a
  card on the dashboard ("Your daily check-in") until you feel like it — so
  opening Sprout for a 3 a.m. feed never means getting past questions about
  yourself first. "Not today" puts the card away until tomorrow.
- 🔕 Wellbeing tracking can now be **switched off entirely** (Settings → Daily
  check-in): no card, no shortcut, nothing asked. Past check-ins are kept and
  come back if you turn it on again — as do the per-question toggles.
- 🌱 **Growth spurt periods**: the dashboard now shows a gentle note while
  your baby is in — or a few days from — one of the typical growth spurt
  windows (around 1, 3, 6 and 9 weeks, then 3, 6 and 9 months), reassuring you
  that extra hunger and fussiness are normal. An **opt-in alert** (Settings,
  off by default) can also give you a heads-up when such a period begins.
- 🗂️ Tracking screens (Feeding, Sleep, Diapers, Growth) are now
  **history-first**: the log list fills the screen — newest entry on top,
  grouped under Today/Yesterday/date headers — and the log form opens in a
  bottom sheet from a "+" button, so recent entries stay visible while
  logging. The Growth screen keeps its weight-trend chart on top; the live
  breastfeeding bar is unchanged.
- 📟 New **home-screen widget** showing the side of the last breastfeed (the
  side of the last stretch when a session switched sides) and how long ago it
  was ("2 h 15 min ago"). While a session is being timed it switches to the
  current side with a live ticking timer. Refreshes whenever a feed is
  logged, and every 30 minutes in between; tapping it opens the app straight
  on the Feeding screen.
- ⏱️ A live breastfeeding session now **survives the app being killed**
  (restored from disk when the app reopens).

## [1.3.0] — 2026-07-02

First version published on **Google Play**.

- 🌍 Store listing localized into the app's 7 languages (with pt-PT and
  pt-BR variants).
- 🖼️ Store graphics (icon, feature graphic) and high-resolution screenshots.
- No app-behaviour changes since 1.2.0.

## [1.2.0] — 2026-07-01

- 🍼 Breastfeeding sessions now track **per-stretch timing**: each stretch on
  a side is recorded with its time range, sessions can be logged manually as
  a sequence of sides (e.g. left → right → left), and the feeding history
  shows an expandable per-stretch breakdown.

## [1.1.0] — 2026-06-30

- 🍼 Breastfeeding timer is now a **full-screen session view**; feeds can be
  logged with a manual length, and existing feeding logs are editable.
- 🧷 Diaper log reworked — a change is now a checklist of what's present
  (urine and/or stool) rather than a single type, and stool changes can
  record a colour from a predefined scale inspired by infant stool colour
  cards (healthy yellow/green/brown, the pale/clay/white range, plus black
  and red). Existing entries are migrated automatically.
- 🏠 Fixed the Home tab restoring the wrong screen after using a Home
  shortcut.

## [1.0.0] — 2026-06-28

First public release (GitHub).

- 🍼 Feeding log — breast (left/right/both), bottle (ml), and solids.
- ⏱️ Live breastfeeding timer with side switching.
- 😴 Sleep log — naps and nights with automatic durations.
- 🧷 Diaper log — wet / dirty / mixed.
- 📏 Growth — weight, height, head circumference, with a weight-trend chart.
- 💊 Treatments — per-baby medications with scheduled reminders.
- ⏰ Feeding reminders (opt-in) — max time between feeds, with a per-baby
  override.
- 👶 Multiple babies (twins/siblings), with stop-tracking and delete.
- 💚 Postpartum check-ins — mood, bleeding, breast comfort, notes — one
  question per page, tailored by capability (gave birth / breastfeeding)
  rather than role.
- 🏠 Dashboard summarising today's feeds, sleep and diapers.
- Two-tab wellbeing board with per-parent edit permissions.
- 🌍 7 languages — English, French, Italian, German, Spanish, Polish and
  Portuguese — following the system language, with an in-app picker.
- Fully offline (Room/SQLite); no accounts, no cloud, no tracking.
