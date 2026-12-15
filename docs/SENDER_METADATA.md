# Sender metadata

This page lists every value that another person chooses and that reaches your phone: a contact in a private chat, a group member, a group creator, a channel author, a commenter, someone who asks to add you, and someone who introduces you to a contact. For each value it says what the sender controls, what your phone checks when the value arrives, how the app uses it, and what is still up to the sender.

The rule behind it: the wire formats stay as they are, so a phone running 3.0.19 and a phone running this version understand each other. All new protection sits on the receiving side, where it changes only what your phone shows and how it sorts.

## One cleaner for text from other people

Names and text written by someone else pass through one shared cleaner before they are shown (`SenderText` in the Android app, built on `DisplayNames`). Contact names shown through the contact list helper use `DisplayNames` directly, which removes the same hidden characters but does not shorten, because contact names are already limited to 50 bytes. One place still shows text without a cleaner; it is listed under "Known gaps" below. The cleaner has three forms.

Names (names in contact requests and in the "same link" dialogs, group names, group member names, the name a member picks for a post, creator names in invitations, channel names, comment authors, deleted channel notices):

- control characters, formatting characters (including all direction overrides, embeddings, isolates and direction marks), line and paragraph separators, broken surrogates and private use characters above the basic plane are removed
- a zero width joiner or non joiner stays only between two visible characters, so joined emoji and Persian or Indic spellings still work
- emoji tag characters stay only after a flag
- invisible Hangul filler letters are removed, so a name cannot look empty
- any run of spaces becomes one space, and the name is trimmed
- the name is put into Unicode normal form C
- at most eight stacked combining marks follow one letter; the tallest stacks in everyday writing, such as Tibetan stacks for Sanskrit words or Myanmar syllables, stay at or below eight, while longer runs are only used to make text tower over the lines around it
- the name is cut at 64 characters with an ellipsis; the cut moves back to the start of the last whole character, so it never splits a joined emoji, a flag or a letter from its marks
- very long input is shortened to a safe length before it is cleaned, so a huge name costs no more work than a long one
- where a name sits inside a sentence, it is wrapped so that right to left letters in the name cannot reorder the sentence around it

Message text (private messages, edited text, secret notes, introduction text, group posts, channel posts and comments, the note in a contact request):

- line breaks and tabs stay; carriage returns and Unicode line and paragraph separators become plain line breaks
- other control characters are removed
- direction overrides, embeddings and isolates are removed, so a message cannot make a link or a file name read backwards; the left to right, right to left and Arabic letter marks stay because mixed language text needs them
- zero width joiners and non joiners stay between two visible characters, and also next to an Arabic, Syriac, N'Ko or Mandaic letter, where they choose the letter form at the end or start of a word; a zero width space stays only between letters of Thai, Lao, Khmer, Myanmar or Tibetan, where it marks word breaks; the Mongolian vowel separator stays only between Mongolian letters; the Arabic and Syriac signs that are written before numbers stay; the Egyptian hieroglyph and shorthand format controls, which arrange signs into groups, stay
- other invisible formatting characters, such as the word joiner, the byte order mark and the soft hyphen, are removed
- the text is put into normal form C, at most twelve stacked combining marks follow one letter, and text longer than the most a stock sender can deliver in one private message (about one million characters) is cut with an ellipsis at the start of the last whole character
- normal form C also replaces CJK compatibility ideographs with their unified form; this changes only what is shown, and copying still gives the sent text

Single lines (previews in the home list, the pinned message banner, reply quotes) use the message rules, then join all lines with single spaces and stop at 512 characters, again at the start of the last whole character. Very long input is shortened before it is cleaned. Reactions in private chats and in channels use the single line rules and are not shown when they are longer than 16 characters.

Text that the app writes itself, such as notices about invitations and introductions, is not passed through the message cleaner, because that would also remove the wrapping the app puts around names. Instead the names inside it are cleaned and wrapped before the notice is put together.

Copying a message copies the text the sender sent, not the cleaned text.

## Sender clock

Every message carries the time the sender's phone gave it. The receiving phone already refuses a private message, group post or avatar dated more than 24 hours ahead of its own clock, and a negative time. There is no lower limit, because a message can be delivered days after it was written when the other phone was offline.

New in this version:

- A private message dated more than 5 minutes after it arrived is shown and sorted at the time it arrived plus 5 minutes. Only for those messages, the phone stores the arrival time next to the message. The sender's own time is kept and still used where the protocol needs it (the disappearing timer setting, edit and pin order).
- The chat list uses the same rule, so a contact can no longer keep their chat at the top for a day by dating messages ahead.
- When you send a message, your phone dates it at least one millisecond after the newest message in the chat, including your contact's, using the time your contact's phone gave. This stays as it was, with no limit, because two parts of the protocol depend on it: an introduction stops when a reply is not dated after the request, and the disappearing timer setting ignores a change that is not newer than the last one, so a contact whose clock runs fast would otherwise undo your timer change. Your phone keeps that newest sender time apart from the corrected time it uses for display and sorting. A reply to a contact whose clock is ahead therefore carries the later time, and your own chat shows it at that time.
- A group post is shown and sorted at its arrival time plus 5 minutes when it is dated later than that. Group posts already stored their arrival time, which also starts their disappearing timer.
- Disappearing timers do not change. Private messages count down from when you read them, group posts from when they arrived, channel posts from the time the channel owner stamped them; none of this uses the corrected time.

## Private chats

| Value | Sender controls | Checked on arrival | Used for | Still up to the sender |
|---|---|---|---|---|
| Message time | any time up to 24 hours ahead | not more than 24 hours ahead, not negative | order, time label, chat list | backdating to any earlier time |
| Text | up to the maximum message size | UTF-8 length; voice memo prefixes must be in the current format | shown in the bubble | the words; cleaned before display |
| Edited text | text for one of their own messages | length, not a voice, call or secret note form, their own message only, edit time at most 24 hours after the original time | replaces the shown text | when the edit is made: both times come from the sender's clock |
| Delete for everyone | target message id | 32 bytes, their own message only | removes the message | timing |
| Reaction | one value | must be one of six emoji or six fixed words | shown under the message | which of the twelve |
| Reply target | message id | 32 bytes | the quote is built from your own copy; missing targets show as unavailable | which message is quoted |
| Attachment type | a type string | 1 to 80 bytes; for images and videos the bytes are checked against the type before display | choosing image, video, audio, sticker or file | the label of a file attachment |
| Attachment size | total size and chunk count | 1 byte to 10 MiB, at most 100 chunks, checked against the stored chunks and a hash tree | download limits | none beyond the limits |
| File name, image size, sticker pack | not sent | | | |
| Disappearing timer | timer in milliseconds | 1 minute to 365 days | deletes the message after you read it; mirrors the chat setting | any value in range |
| View once | a flag | only with exactly one image or video and no text | the media opens once | nothing else |
| Voice memo length | stated in the memo text | the stated length inside the encrypted payload is range checked | the player shows the length of the decoded audio, not the stated one | the stated number |
| Link preview | title, description, address, image | address must be printable ASCII http or https with a host; title and description lose control and formatting characters | the preview card | the words; this version never sends previews |
| Call log text and old call signals | a text that starts with `VOICE_CALL:` or with the old in-band call signal marker | new: refused on arrival, in chats and over the nearby mesh | nothing; calls are logged from signed call records only and no current release sends these texts. Such messages received before this version are not shown and count as read when the chat is opened | nothing |

## Groups

| Value | Sender controls | Checked on arrival | Used for | Still up to the sender |
|---|---|---|---|---|
| Group name | creator, at creation | 0 to 100 bytes; signed by the creator and bound to the group id | title, list row, invitations | the words; cleaned and capped at display |
| Creator name | creator | 1 to 50 bytes, signed | invitations, waiting banner | the words; cleaned and wrapped at display |
| Member name | joiner, or the creator when adding | 1 to 256 bytes | labels, admin screens | the words; cleaned at display |
| Name on a post | any member | 0 to 256 bytes, signed | shown next to the verified name | an alias; a name that looks like a generated incognito name is shown as incognito |
| Post text | any member | length | bubble, quotes, pinned banner, list preview | the words; cleaned at display |
| Post time | any member | not more than 24 hours ahead | order, time label, list order | backdating; future dates are now corrected to arrival plus 5 minutes |
| Post delete | the author | signature, own posts only | removes the post | timing |
| Media type | any member | 0 to 64 bytes | the viewer checks the bytes before opening | the label |
| Voice or video length | any member | up to about 49 days | the length label | the number |
| Group timer | creator, signed | 0 or 1 minute to 365 days | timer for new posts, counted from arrival | any value in range |
| Post timer | any member | 1 minute to 365 days | the shorter of the post timer and the group timer | a shorter timer for their own posts |
| Pin, roles, permissions, removal | creator or admins, signed | ranges and signatures | group behaviour | as the group rules allow |

## Channels

| Value | Sender controls | Checked on arrival | Used for | Still up to the sender |
|---|---|---|---|---|
| Channel name and description | owner, signed | signature only | title, list, settings | the words; the name is cleaned and capped at display |
| Post text and edits | owner and editors; member posts go through the owner | body length, signature | feed, pinned banner, comments screen | the words; cleaned at display |
| Post time | stamped by the owner's clock, to the hour | none on the subscriber | channel list order, edit window, post expiry | the owner's own clock |
| Post expiry | owner | none on the subscriber | when a post is removed | any value |
| Attachment type and size | owner | at most 8 attachments; type and size are bound into the encryption | label, size label | new: a downloaded attachment whose size differs from the stated size is refused; a negative stated size is not shown |
| Comment text and name | commenter, checked and passed on by the channel owner | body up to 1024 and name up to 64 characters | comments screen | the words; cleaned at display |
| Reaction | any reader, passed on by the channel owner | owner accepts up to 32 bytes | counts under a post | new: cleaned, and a reaction longer than 16 characters is not shown |
| Member and applicant names | readers | 1 to 64 bytes on the owner | owner screens | the words; cleaned at display |
| Deleted channel notice | owner's channel name | signature | home list notice | new: cleaned and wrapped |

Channel post times are not corrected on arrival because the subscriber keeps no arrival time for them and only the channel owner can set them.

## Contacts, requests and introductions

| Value | Sender controls | Checked on arrival | Used for | Still up to the sender |
|---|---|---|---|---|
| Contact name | the person, during contact exchange | 1 to 50 bytes, signed in the exchange; reserved names refused when the contact is added | everywhere a contact appears unless you set a nickname | the words; cleaned at display, and shown with your nickname when you set one |
| Request name | the requester | 1 to 50 bytes; control and direction characters removed before storage | request list and detail | the words; new: cleaned again at display |
| Request note | the requester | up to 200 characters and 800 bytes | request detail | the words; new: cleaned at display |
| Request time | the requester | not negative | only a notice when the clocks differ by more than two days | the number |
| Introduced name | the introducer | 1 to 50 bytes | introduction card and notices | the words until both sides finish the exchange, which binds the name; new: cleaned, capped and wrapped in notices |
| Introduction text | the introducer | length | introduction notice | the words; new: cleaned at display |
| Avatar | the contact | type up to 80 bytes, size up to the message limit | picture | the picture; the bytes are checked before decoding |

## What we send

Checked in this version:

- No message carries a time zone, a locale or a device model.
- Message times are exact milliseconds of your clock. They are not rounded, because message ids, the order of your own messages and the edit window rely on each new message being dated later than the last one.
- Channel times are rounded to the hour.
- Photos are re-encoded as JPEG without camera data. Their pixel size is the camera size divided by a power of two, which can hint at the camera; changing that belongs to the image pipeline and is not part of this change.
- Group voice and video posts state their length in milliseconds.
- No file names are sent in chats, groups or channels.
- Your replies are still dated after the newest message from your contact, because introductions and timer changes depend on that order (see Sender clock).

## Known gaps

These are still up to the sender and are not changed here:

- The channel description is shown on the channel settings screen without the cleaner. The name of the same channel is cleaned everywhere.
- A private message can be dated at any earlier time. A delayed message and a backdated one look the same to the receiver.
- The 24 hour edit window compares two times that both come from the sender's clock.
- When you accept a contact request, the nickname field is filled in with the name the requester chose. It is cleaned when you save it, but it is still the requester's choice unless you change it.
- A group member can pick a post name that looks like a generated incognito name. The post is then labelled as incognito instead of with the verified name the receiver knows.
- Voice memos in private chats are sent in the older message form, which carries no disappearing timer. The memo itself therefore never disappears, and the receiving phone switches its disappearing messages setting for that chat off, as it does for any message without a timer. Fixing this needs a change on the sending side together with the timer code.
- Channel post expiry and post times are trusted from the channel owner, who also controls the channel. A very large expiry value can add up past the largest number and make a post look expired at once.
- A group settings record and a group pin are ordered by their own signed time, which is not checked against the clock.
- Group invitations and introduction notices in a private chat are still shown and sorted at the time the sender gave them; only private messages and link previews get the arrival correction.
- Private messages that arrived before this version were stored without an arrival time, so a message dated ahead before the upgrade keeps its sender time in the chat and the chat list. Because nothing more than 24 hours ahead was accepted, such a time is in the past at most a day later.
- A reply to a contact whose clock is ahead carries that contact's later time, as described under Sender clock, and is shown at that time on both phones.
