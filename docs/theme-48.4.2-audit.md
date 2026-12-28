# TikTok 48.4.2 theme checks

The reference run used a Galaxy A56, Android 17, TikTok 48.4.2 (2024804020), BlueIT 1.2.3-dev.484234 and Arctic Blue. TikTok's own appearance was Light with device sync off. Keep these settings for the first comparison. Do not mask failures by switching TikTok to Dark.

## Observations on the reference build

| Area | What to check on a new build |
| --- | --- |
| Home, For You and STEM | Author, date, translated captions and descriptions nearly disappear over black. Check both bright and dark frames, also the action counts and bottom tab labels. |
| Following and Friends | The lower tab labels stay dark. Friends has a dark title and search icon over the video. A newsletter prompt was white. |
| Community | White gutters surround the two-column tiles. Captions, upper tabs, status icons and bottom navigation have very low contrast. Confirm after leaving and returning. |
| Comments | The entire sheet, sorting popup, composer, and bottom inset are white. The close button and contributor names almost disappear. Check native comment bodies as well as TextViews. |
| Share | On the dark sheet the title, close and search icons, recipient names and hint are nearly black. Dismiss without choosing any destination. |
| Search | The suggestions header and feedback menu are white. The back icon, placeholder and suggestions are too dark. Check before and after the keyboard closes. |
| Inbox | The status area and header are white and the title is almost white. White corners show behind the bottom navigation. Inspect the overview without opening messages. |
| Profile and drawer | A full-width white header shows through the drawer. Counters, actions, grid icons and drawer labels are too dark. Compare before and after opening settings. |
| Offline videos | The automatic adjustment prompt is white. Playback uses a separate activity with dark captions and author metadata. |
| Activity center and keyword filters | These screens stayed light in SparkActivity. Check system icon contrast independently of the embedded page. |
| Content preferences, Data Saver, Playback | The list or card stays white, the back icon and title stay dark over a dark bar. Check the curved card ends. |
| Display | The section label and device-sync row are white, the light and dark option labels barely visible. Preserve both preview illustrations and the chosen setting. |
| Notifications and in-app notifications | Check the white areas above the header and just above Android navigation. The cards themselves already followed the theme. |
| Text size preview | The back arrow and the size slider have low contrast. Leave the slider unchanged. |

## Controls and limits

The main settings list, Language, Accessibility, BlueIT settings, Interface and the theme picker already had themed surfaces. Verify them again after the update. Keep video content, avatars, unread counts, the create button and switch states unchanged. Retest Default to check restoration.

Do not infer a visual pass from a successful patch run or a palette test. The original review did not inspect private messages, histories, payment and security screens, contact import, account switching, the camera, or live sessions. No screen captures, chats or user identifiers are required in test reports.

## Physical comparison with 1.2.3-dev.484238

The update preserved the account and theme. The same 37 BlueIT patches and Morphe's Disable Play Store updates were selected. The crash buffer did not record a new TikTok failure during the 100-second sample after launch.

- Improved on the device: author, publication date, hashtags and descriptions in For You and STEM, bottom tab labels, profile header and counters, profile drawer text, share title and recipients, search suggestions and the back arrow.
- Still visible: dark tab icons on profile and inbox, dark profile grid icons, inconsistent top feed tabs and secondary overlays, white gutters in Community, white inbox header and bottom corners, white comment panel, white search header, white feedback sheet, and white notification insets. Check both regular and shopping comment panels.
- Regressions: the search heading and content preference row labels became light over a white backing. Verify the background and foreground together after initial load and a second navigation.
- Extra baseline findings: the BlueIT single-choice dialogs for Startup feed and Download quality used a white platform window. The filename editor and theme picker had the correct palette. The profile avatar prompt was white.

## Physical comparison with 1.2.3-dev.484241

The device was updated in place using the same 38 selections. Morphe reported 20 warnings including a patcher compatibility warning. TikTok was still on Light and the BlueIT palette remained active. ADB recorded one stable process after launch and zero new TikTok crash lines over the first 100 seconds. This is a short observation, not a long-term stability result.

| Screen | Confirmed on the Galaxy A56 | Still visible on this build |
| --- | --- | --- |
| For You | White author, date, descriptions, hashtags, action counts and bottom labels on light and dark scenes. | The translation action and a LIVE preview badge stayed dark. The upper tabs were partly black on first launch, then white after returning from another tab. |
| Profile and drawer | Dark full-width header, readable counts and menu items, visible grid controls and four bottom icons. | A small drop-down indicator near the account name is dark. |
| Inbox overview | Dark status area and header with readable text and icons. | The four corners behind the rounded bottom bar are white. Pale text on cyan prompts lacks contrast. No messages were opened. |
| Community | Status icons and lower navigation are readable. | White gutters between tiles. Near-black captions, author names and upper tabs on dark surfaces. |
| Comments | Body text remained readable in two regular videos. | White sheet including the composer and system navigation. Almost invisible names, close button and input hint. |
| Share | Dark panel with readable title, names and action labels. | Search and close icons are too dark. No recipient was chosen. |
| Search | The suggestions header stayed dark with a readable title, with and without the keyboard and after dismissing the menu. | The hint and LIVE recommendations were dark on dark. The feedback menu stayed white. No query or report was sent. |
| Content preferences | All eight rows are readable on dark surfaces, including after returning from the keyword screen. | The separate keyword filter page remained light. |
| Notifications and in-app notifications | Both the top and bottom white strips disappeared on both pages. | No white edges observed on re-entry. |
| Playback, Data Saver, Display | The main cards and labels now follow the theme. Both native appearance previews are intact. | Narrow white rounded caps above and below Playback and Data Saver, and below Display. |
| BlueIT Startup feed and Download quality | Both dialogs are dark with readable choices. | A left radio and a second right checkbox show the same selection. |

[Build and Android emulator checks](https://github.com/BlueDragon4251/tiktok-patches-for-morphe/actions/runs/52303862518) passed all ten jobs. The 39 isolated applications cover 37 BlueIT patches and two Morphe extras. The manager profile used 38 patches and the other combination used 39. Each emulator passed 38 automated function checks and 27 flag checks. These checks do not verify every feature visually.

## Scope of the follow-up

The next source revision isolates the bottom bar from inbox rows, targets preference wrappers and comment panels, and adjusts label and single-choice handling. The device table describes 484241 only. Repeat affected rows on a future build before marking them fixed. The baseline-only entries above, including the activity center and offline player, still require another comparison. Default restoration was covered by automated checks only.
