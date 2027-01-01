# When the frame never arrives

Written before the code, because the words decide whether a person understands the
failure or stares at a black screen. Three cases, three screens. Each one says what
happened, whose fault it is not, and one thing to do next.

## 1. The game process ended before it drew a frame

This is the renderer failing, not the game crashing and not the person's setup.

**Title:** اللعبة ما وصلتش للشاشة
**Body:** التشغيل بدأ، واللعبة قفلت قبل ما ترسم أول إطار. غالباً الرندرر «{renderer}» ما قدرش يفتح سياق الرسوميات على جهازك.
**Buttons:** جرّب رندرر ثاني · شوف اللوج

Pressing the first button switches the instance's renderer to the one this build
offers next (LTW first, then MobileGlues, and the other way round if the failing one
was already the first) and starts the launch again. It is a switch, not an instruction
to go and find the setting.

**What it must not say:** "crashed". Nothing crashed. The process ran, reached the
renderer, and stopped there, and the log proves where.

## 2. The deadline passed with the process alive and no frame marked

The process is running and silent: it never reached the frame marker.

**Title:** اللعبة شغالة وما رسمتش
**Body:** العملية شغالة، بس ما وصلنا منها إطار خلال {seconds} ثانية. ممكن الرندرر معلّق، أو اللعبة بتنتظر شي ما وصلها.
**Buttons:** وقّف التشغيل · جرّب رندرر ثاني · شوف اللوج

The first button is first on purpose: a process that is alive and silent is the one
case where the person should be able to stop it without hunting for the notification.
Stopping writes the attempt record with stage `stopped-by-person`, so the next log says
who ended it.

## 3. The game drew a frame and then ended

Not a failure to explain away. The outcome card already covers it (`outcome_ok` when
the exit was clean, `outcome_crashed` when it was not), and the log is offered beside
it. The one rule here: never show case 1 or 2 after a frame was marked, because the
person will read it as "it never worked" when it did.

## The words in the log

Every one of these cards carries the log path, the renderer id and the stage the
launch reached, in the same order, so a report pasted into a chat is enough to tell
which of the three happened without asking.
