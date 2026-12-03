# Snaptube clean-room behavioral clone specification

**Status: INCOMPLETE — artifact declarations mapped; black-box runtime behavior UNKNOWN.**

This is a version-scoped, evidence-indexed discovery specification, not a claim that every feature or transition has been observed. It must not be used as a completed compatibility contract. No original implementation, decompiled code, images, icons, animation data, fonts, or executable assets are included. Component identifiers, resource identifiers, short diagnostic labels, and configuration facts are evidence locators, not a proposed implementation architecture. Write new code and new UI copy/assets independently.

## 1. Subject and method

- Selected local APK: `snaptube-youtube-downloader-and-mp3-converter-7-63-0-76330710.apk`.
- SHA-256: `ea437607ec5e00f9f246e8fa858f914641dbda3a19a32d881c7a929aba593d50`.
- Package: `com.snaptube.premium`; label: Snaptube; version name `7.63.0.76330710`; version code `76330710`. [B1]
- Declared minimum Android SDK 21, target/compile SDK 35; packaged native ABIs `arm64-v8a` and `armeabi-v7a`. These are package declarations, not installation or device compatibility test results. [B1]
- ZIP inventory: 3,507 entries, including six DEX files. DEX code and native routines were not decompiled or inspected. [Z1]
- Local package metadata and resource declarations were inspected with `aapt`; bundled site/language data were read as metadata. This is supplemental artifact inspection, not black-box execution. [B1, M1, R1, X1–X7, A1]
- No app installation, launch, interaction, account sign-in, media download, network capture, or private app-data inspection was completed. No runtime success, runtime error, live endpoint, or on-disk schema is confirmed.

### Evidence classes

| Class | Meaning | Implementation use |
|---|---|---|
| DECLARED | Exact resource, manifest, or configuration fact exists in this APK | Candidate capability; reachability and execution remain UNKNOWN |
| OBSERVED | App action and resulting screen/network/file effect were captured | None obtained for app behavior in this run |
| UNKNOWN | No adequate evidence, or a declaration does not establish behavior | Do not silently invent compatibility behavior |

Every feature row below is a **candidate requirement**, with DECLARED evidence and UNKNOWN runtime semantics unless explicitly stated otherwise. Descriptions paraphrase resource intent; they are not observed assertions. No address/function citation is fabricated: no machine-code functions were examined.

### REA record and execution limits

| ID | Actual operation/result | Scope |
|---|---|---|
| REA-D1 | `list_adb_devices`, Evidence `ev_8d2cb8e79637841a83c0d19110c06f24e1c85988d89f342e0e2eb074357c5358` | One online TCP Android device, model SM_S948B; device kind UNKNOWN |
| REA-D2 | `resolve_adb_packages(query="snaptube")`, Evidence `ev_7ebae45b6119b8debff442616bb4b146031063c4a27b11c1e1cba3ac6c7ed76f` | Zero installed package-name substring matches at observation time; this is not a search of display labels |
| REA-BLOCK | `open_binary`, `decode_android_resources`, and `inspect_adb_package` rejected before execution | Client returned `MCP tool call requires approval, but approval policy is never`; no APK-analysis Evidence was produced by these calls |

The actual REA evidence supports discovery only. All other findings are explicitly ordinary-tool artifact findings. Approval settings were not modified; rejected operations were not retried. Permission to install/use the connected phone was requested and had not been received when this document was prepared.

## 2. Evidence locator convention

All APK locators below refer to the exact SHA-256 above. `M1:L<n>` means the manifest's decoded XML line marker reported by `aapt`, not a Java line or raw binary offset. Resource IDs are Android resource IDs, not executable addresses. Default-locale strings were inspected; localized variants and runtime-selected copy were not compared.

| ID | Reproducible source | What it proves |
|---|---|---|
| B1 | `aapt dump badging <APK>` | Package/version/SDK/ABI/permission declarations |
| M1 | `aapt dump xmltree <APK> AndroidManifest.xml` | Components, intent filters, permission and application declarations |
| R1 | `aapt dump --values resources <APK>`; default configuration | Named resource ID and literal presence; 1,921 default string entries parsed |
| X1 | `xml/download_settings`, ID `0x7f150002`, archive path `res/WM.xml` | Download preference declarations |
| X2 | `xml/notification_settings`, ID `0x7f15000a`, `res/hd.xml` | Notification preference declarations |
| X3 | `xml/playback_settings`, ID `0x7f15000b`, `res/8I.xml` | Playback preference declarations |
| X4 | `xml/snaptube_settings`, ID `0x7f15000c`, `res/i3.xml` | Settings hierarchy and navigation keys |
| X5 | `xml/theme_daynight_settings`, ID `0x7f150012`, `res/5Z.xml` | Theme preference declarations |
| X6 | `xml/fileprovider_paths`, ID `0x7f150003`, `res/5G.xml` | Declared sharing roots, not actual save locations |
| X7 | `xml/network_security_config_release`, ID `0x7f150009`, `res/uM.xml`; referenced by `0x7f150007` | Cleartext allowed and system trust anchor declaration |
| A1 | APK member `assets/full_sites.json`, zero-based entry ordinal | Bundled navigation URL candidates, not working integrations |
| A2 | APK members `assets/languages.json`, `assets/country_languages.json` | Language metadata; 88 entries in languages.json |
| Z1 | Python ZIP central-directory inspection and SHA-256 of APK | Member presence and archive identity |
| U0 | No runtime trace/capture supplied or obtained | Explicit absence of evidence, not absence of a feature |

Read X1–X7 with `aapt dump xmltree <APK> <archive-path>`. Original resource dumps are not distributed with this spec; the evidence appendix retains only selected short text and identifiers needed to audit findings.

## 3. Feature, screen, input/output and edge-case matrix

For every row: **DECLARED** candidate; actual screen layout, activation conditions, ordering, input validation, side effects, and state transitions are **UNKNOWN** unless separately documented. Edge-case questions are probes to resolve, not assumed expected behavior.

| ID | Candidate screen/capability | Inputs → declared output intent | Edge cases / unresolved contract | Evidence |
|---|---|---|---|---|
| F01 | Launch and language choice | Language choice → localized interface and restart prompt | UNKNOWN: First-launch sequence, default locale, cancel, RTL, persisted selection | R1: `string/choose_your_language` (`0x7f1100df`); `string/apply_new_language` (`0x7f110079`) |
| F02 | Home/explore and legacy variant | Launch/navigation → explore content | UNKNOWN: Variant selection, feed ordering, offline/empty/loading; M1:L215,L298 | R1: `string/tab_sites` (`0x7f1105bf`) |
| F03 | Site catalog and speed dial | Select/add site → navigate/bookmark/speed-dial item | UNKNOWN: URL/title rules, duplicate sites, reorder/remove | R1: `string/add_new_site` (`0x7f110048`); `string/checkbox_add_to_homepage` (`0x7f1100da`); `string/bookmark_my_website` (`0x7f1100a2`) |
| F04 | Bookmarks | Bookmark action → saved site indication | UNKNOWN: Duplicates, edit/delete, sync, order | R1: `string/browser_bookmarked` (`0x7f1100a6`); `string/dialog_prompt_add_to_bookmark` (`0x7f11019c`) |
| F05 | Online search | Keywords → results or no-result suggestion | UNKNOWN: Whitespace, Unicode, pagination, encoding, debouncing | R1: `string/app_search_no_input` (`0x7f110073`); `string/search_no_results_title` (`0x7f1104c5`); `string/search_no_results_subtitle` (`0x7f1104c4`) |
| F06 | Search filters | Duration/upload-age selections → filtered results | UNKNOWN: Exact boundaries, inclusivity, timezone, combinations | R1: `string/video_filter_duration_short_name` (`0x7f110716`); `string/video_filter_duration_medium_name` (`0x7f110714`); `string/video_filter_duration_long_name` (`0x7f110712`); `string/video_filter_uploadtime_today_name` (`0x7f110719`); `string/video_filter_uploadtime_week_name` (`0x7f11071a`); `string/video_filter_uploadtime_month_name` (`0x7f110718`) |
| F07 | Search history | Clear history → confirmation and cleared feedback | UNKNOWN: Retention, deduplication, signed-in vs local history | R1: `string/p4_search_clean_history_dialog_message` (`0x7f11041b`); `string/p4_search_clean_history_toast` (`0x7f11041d`) |
| F08 | Browser tabs | New/close tabs → normal or incognito tab list | UNKNOWN: Back/forward/reload, popups, restored tabs and incognito isolation | R1: `string/browser_tab_normal` (`0x7f1100a9`); `string/browser_tab_incognito` (`0x7f1100a8`); `string/new_incognito_tab` (`0x7f1103ce`); `string/close_all_tabs` (`0x7f110139`); `string/close_incognito_tabs` (`0x7f11013c`) |
| F09 | Video browser/resource discovery | Open/play a video → resource detection/download availability | UNKNOWN: No detail page; absent video tag; inaccessible disabled item | R1: `string/dialog_message_not_in_detail_page` (`0x7f110193`); `string/dialog_message_wait_for_video_tag` (`0x7f110194`); `string/click_gray_download_btn_prompt` (`0x7f110133`) |
| F10 | External share/import | Android SEND text/image → dispatcher; SEND/SEND_MULTIPLE media → vault route | UNKNOWN: Multiple links, MIME mismatch, malformed extras, content grants; see §6 | R1: `string/play_with_snaptube` (`0x7f11044e`) |
| F11 | Clipboard link prompt | Copied link → offer to download | UNKNOWN: Clipboard permission, non-URL, repeated prompts, background restrictions | R1: `string/copy_link_title` (`0x7f110167`); `string/copy_link_notification` (`0x7f110166`) |
| F12 | Download link validation | Link input → valid-link prompt or resolver failure | UNKNOWN: Scheme allowlist, short URLs, redirects, expired/signed URLs | R1: `string/please_enter_a_valid_download_link` (`0x7f110467`); `string/resolve_failed` (`0x7f1104aa`) |
| F13 | Format selection | Media resource → select audio/video format; missing selection prompt | UNKNOWN: Availability per source; size unknown; cancellation; stale selection | R1: `string/download_as` (`0x7f1101ab`); `string/more_formats` (`0x7f11037f`); `string/select_format_toast` (`0x7f1104d3`) |
| F14 | Audio formats | Format choice → MP3 or M4A candidate | UNKNOWN: Container/codec/bitrate truth, metadata, conversion dependencies | R1: `string/music_classic_option` (`0x7f1103b0`); `string/music_classic_320k_label` (`0x7f1103af`); `string/mp3_160k_discription` (`0x7f110383`); `string/music_fast_128k_description` (`0x7f1103b2`); `string/music_fast_discription` (`0x7f1103b4`) |
| F15 | Video quality choices | Resolution selection → video variant | UNKNOWN: 144p,240p,360p,480p,720p,1080p,2K,4K are labels, not guaranteed outputs | R1: `string/video_144p_description` (`0x7f110703`); `string/video_240p_description` (`0x7f110705`); `string/video_360p_description` (`0x7f110707`); `string/video_480p_description` (`0x7f110708`); `string/video_720p_description` (`0x7f11070a`); `string/video_1080p_description` (`0x7f110702`); `string/video_2K_description` (`0x7f110706`); `string/video_4K_description` (`0x7f110709`) |
| F16 | Prepare/process/convert | Selected variant → size confirmation, file processing and conversion progress | UNKNOWN: Progress units, unknown total, cancellation, partial files | R1: `string/download_confirming_file_total_size` (`0x7f1101ae`); `string/download_creating_file` (`0x7f1101b0`); `string/converting_mp3_progress` (`0x7f110163`) |
| F17 | Download queue | Create task → pending/downloading/completed/failed labels | UNKNOWN: Concurrency, priority, atomicity, restart recovery; §4 | R1: `string/status_pending` (`0x7f1105a5`); `string/status_downloading` (`0x7f1105a0`); `string/status_success` (`0x7f1105a7`); `string/status_failed` (`0x7f1105a1`) |
| F18 | Queue controls | Pause/resume all; delete task; download again → queue action | UNKNOWN: Delete-task vs delete-file semantics; partial-file retention | R1: `string/download_pause_all` (`0x7f1101bd`); `string/download_continue_all` (`0x7f1101af`); `string/delete_single_download_tasks_tips` (`0x7f110188`); `string/button_download_again` (`0x7f1100b4`) |
| F19 | Batch/playlist download | Selected playlist items → task count; cancellation prompt | UNKNOWN: Partial enqueue failure, duplicate items, max batch size | R1: `string/download_playlist_title` (`0x7f1101bf`); `string/batch_download_count` (`0x7f110088`); `string/close_batch_download` (`0x7f11013a`); `string/trash_download_some_failed` (`0x7f11061f`) |
| F20 | Network-aware queue | Mobile-data preference/network changes → waiting labels | UNKNOWN: Metered Wi-Fi, roaming, interruption recovery, byte-range resume | R1: `string/status_pending_for_wifi` (`0x7f1105a6`); `string/status_offline_wifi_excuting` (`0x7f1105a3`) |
| F21 | Destination picker | Folder selection/create folder → save-path confirmation | UNKNOWN: Missing name/path, removable card, private-folder warning | R1: `string/select_folder_content` (`0x7f1104d1`); `string/create_folder_content` (`0x7f11016b`); `string/toast_not_input_foldername` (`0x7f110608`); `string/download_folder_is_private_title` (`0x7f1101b5`) |
| F22 | Download notifications | Queue progress/completion/failure → notification and tap intent | UNKNOWN: Notification denial, channels disabled, grouped actions, background limits | R1: `string/download_progress_notifcation` (`0x7f1101c0`); `string/notification_title_download_fail` (`0x7f1103fe`); `string/notification_title_download_success` (`0x7f110400`); `string/download_notification_resource_download_complete` (`0x7f1101bc`) |
| F23 | Local media library | Library navigation/local query → downloaded/music/video lists | UNKNOWN: MediaStore refresh, missing files, duplicates, online fallback | R1: `string/tab_title_all_musics` (`0x7f1105c0`); `string/tab_title_all_videos` (`0x7f1105c1`); `string/myfiles_downloaded` (`0x7f1103be`); `string/myfiles_search` (`0x7f1103bf`); `string/myfiles_search_no_result` (`0x7f1103c1`) |
| F24 | File details and ordering | Select file/sort → duration/size/source/format and reordered list | UNKNOWN: Unknown metadata, ties, sort persistence | R1: `string/detail_video_duration` (`0x7f11018b`); `string/detail_video_size` (`0x7f11018c`); `string/detail_video_source` (`0x7f11018d`); `string/detail_video_type` (`0x7f11018e`); `string/sort_by_date_oldest` (`0x7f110582`); `string/sort_by_date_recently` (`0x7f110583`); `string/sort_by_length_largest` (`0x7f110584`); `string/sort_by_length_smallest` (`0x7f110585`) |
| F25 | Local file deletion | Selected file(s) → delete confirmation/result | UNKNOWN: Physical deletion vs record removal vs recycle bin eligibility | R1: `string/myfiles_delete_confirm` (`0x7f1103bd`); `string/delete_record_subtitle` (`0x7f110187`); `string/delete_item_success` (`0x7f110184`) |
| F26 | Recycle bin/recovery | Deleted-item selection → restore or re-download candidates | UNKNOWN: 30-day label; expiry clock; restore collision; removal from disk | R1: `string/recycle_bin` (`0x7f110492`); `string/delete_permanent_days_tip` (`0x7f110185`); `string/recover_deleted_files_title` (`0x7f11048d`); `string/recover_files_download_task_start` (`0x7f11048f`) |
| F27 | Playback | Media selection → play video or play as audio | UNKNOWN: Supported formats, buffering, seeking, rotation, resume position | R1: `string/play_as_audio` (`0x7f110444`); `string/music_play_all` (`0x7f1103b7`); `string/exoplayer_error_load_show_message` (`0x7f11022b`) |
| F28 | Seek gesture | Double tap left/right → stated 10-second seek | UNKNOWN: End boundaries, repeat taps, accessibility equivalents | R1: `string/drag_process_bar_guide` (`0x7f1101cc`) |
| F29 | Playback speed and sizing | Speed/aspect choice → changed rendering/playback | UNKNOWN: Rates 0.5,0.75,1,1.25,1.5,2; fit height/width/original/auto | R1: `string/video_play_speed_slow_half` (`0x7f110724`); `string/video_play_speed_slow_three_quarters` (`0x7f110725`); `string/video_play_speed_normal` (`0x7f110722`); `string/video_play_speed_fast_quarter` (`0x7f110721`); `string/video_play_speed_fast_half` (`0x7f110720`); `string/video_play_speed_fast_double` (`0x7f11071f`); `string/video_player_fill_parent` (`0x7f110726`); `string/video_player_wrap_content` (`0x7f110729`) |
| F30 | Captions and quality switching | Caption/resolution choice → selected track or error | UNKNOWN: Missing captions, auto-generated/translated track, switch unavailable | R1: `string/caption_auto_generate` (`0x7f1100c2`); `string/auto_translate` (`0x7f110083`); `string/no_captions_prompt` (`0x7f1103d7`); `string/resolution_fail` (`0x7f1104a9`) |
| F31 | Play queue/modes | Queue/playlist action → loop/shuffle/single loop | UNKNOWN: Limit value, shuffle algorithm, end behavior, persistence | R1: `string/play_queue_title` (`0x7f11044c`); `string/play_queue_full_toast` (`0x7f11044b`); `string/play_mode_all_loop` (`0x7f110447`); `string/play_mode_random` (`0x7f110448`); `string/play_mode_single_loop` (`0x7f110449`) |
| F32 | Floating playback and lockscreen music | Enable option; Home/Back while watching → miniature player intent | UNKNOWN: Overlay denial, Android restrictions, audio focus/phone calls | R1: `string/content_permission_dialog` (`0x7f11015c`); `string/setting_floating_window_desc` (`0x7f110544`); `string/setting_music_lockscreen_desc` (`0x7f110547`) |
| F33 | Music metadata editor | Title/artist/album/cover and source → file-info update | UNKNOWN: Supported tag formats, encoding, artwork size, failed write | R1: `string/music_title` (`0x7f1103bb`); `string/music_artist` (`0x7f1103ab`); `string/music_album` (`0x7f1103aa`); `string/music_artwork` (`0x7f1103ac`); `string/choose_music_info_provider` (`0x7f1100de`); `string/save_music_info_failed` (`0x7f1104b1`) |
| F34 | YouTube sign-in/library | Sign-in → account library/history/watch-later/subscriptions intent | UNKNOWN: Authentication web flow, token/cookie storage, sign-out cleanup | R1: `string/account_login_youtube` (`0x7f11002b`); `string/account_youtube_library_description` (`0x7f11002d`); `string/account_youtube_history` (`0x7f11002c`); `string/account_youtube_subscribe_description` (`0x7f110030`); `string/youtube_sign_out` (`0x7f11077a`) |
| F35 | YouTube account actions | Like/watch-later/history/subscription actions → action result | UNKNOWN: Expired sessions, private videos, backend errors | R1: `string/add_to_watch_later` (`0x7f11004c`); `string/remove_from_watch_history` (`0x7f11049a`); `string/dialog_subscription_content` (`0x7f11019e`); `string/sign_in_expired_tip` (`0x7f110578`) |
| F36 | Restricted mode | Enable restricted content setting → hide mature content intent/restart | UNKNOWN: Defaults, account interaction, bypass resistance, classifier behavior | R1: `string/settings_restricted_mode_desc` (`0x7f110553`); `string/account_youtube_restricted_mode_restart_tip` (`0x7f11002f`) |
| F37 | Comments/social content | Comment/reply/follow action → social content/results | UNKNOWN: Login/channel required; reachability and feature flags | R1: `string/comments` (`0x7f110142`); `string/comment_replies_hint` (`0x7f110140`); `string/tip_reply_error_by_channel` (`0x7f1105ec`); `string/tip_reply_error_by_login` (`0x7f1105ed`); `string/creators_to_follow` (`0x7f110170`) |
| F38 | WhatsApp status saver | View status externally; return → view/download status intent | UNKNOWN: WhatsApp missing; status not viewed; Android storage grants | R1: `string/whatsapp_status_saver` (`0x7f110765`); `string/view_status_in_whatsapp_to_update` (`0x7f11072f`); `string/watch_full_status_you_want_to_download` (`0x7f11075b`); `string/allow_files_access_to_view_and_download_status` (`0x7f110061`) |
| F39 | Vault import/private download | File/media selection or private download → locked/private file intent | UNKNOWN: No permission/storage/file; atomic move; original file visibility | R1: `string/vault_format_switch_on_toast` (`0x7f1106e6`); `string/vault_empty_tips` (`0x7f1106e4`); `string/vault_lock_failed_no_access` (`0x7f1106e8`); `string/vault_lock_failed_no_space` (`0x7f1106e9`); `string/vault_lock_failed_not_exist` (`0x7f1106ea`) |
| F40 | Vault password and recovery | Set/confirm/change password; security email → protect/reset intent | UNKNOWN: Password rules/attempt limit, auth binding, encryption all UNKNOWN | R1: `string/vault_setting_password_tittle` (`0x7f1106f6`); `string/change_password` (`0x7f1100cc`); `string/security_email` (`0x7f1104c9`); `string/vault_email_verify_guide_verify` (`0x7f1106e3`) |
| F41 | Vault unlock/export | Select vault files → restore original or fallback folder | UNKNOWN: Missing original folder; partial unlock; collision handling | R1: `string/vault_unlock_to_back_up_folder_check` (`0x7f1106f8`); `string/vault_unlock_batch_failed` (`0x7f1106f7`) |
| F42 | Vault search/media preview | Private query/image selection → private results/preview | UNKNOWN: Authentication on reentry, thumbnail leakage, screen capture | R1: `string/vault_search` (`0x7f1106f4`); `string/vault_photo` (`0x7f1106f2`) |
| F43 | Junk cleaner | Grant files/data access; scan/select/clean → estimated/released storage | UNKNOWN: Scan cancellation, OS limitations, protected files, irreversible delete | R1: `string/clean_access_files_hint` (`0x7f1100e2`); `string/clean_access_data_hint` (`0x7f1100e0`); `string/clean_loading` (`0x7f1100f7`); `string/clean_end_no_junk` (`0x7f1100eb`) |
| F44 | Storage cleanup categories | Select large files/WhatsApp/photos/apps → category cleanup intent | UNKNOWN: Selection rules, duplicates/similar photos, file age criteria | R1: `string/clean_home_download_hint` (`0x7f1100f1`); `string/myfiles_wacleaner_hint1` (`0x7f1103c2`); `string/app_manager_delete_hint` (`0x7f110070`) |
| F45 | App manager/uninstaller | Usage access and selection → last-use/size sorting and uninstall intent | UNKNOWN: System apps, missing usage access, cancel OS confirmation | R1: `string/clean_usage_access_tittle` (`0x7f110128`); `string/clean_manager_sort_last` (`0x7f110104`); `string/clean_manager_sort_name` (`0x7f110105`); `string/clean_manager_sort_size` (`0x7f110106`); `string/clean_manager_uninstall` (`0x7f110108`) |
| F46 | Boost/battery tools | Select boost/freeze → claimed optimization/status intent | UNKNOWN: No measured performance/battery effect is confirmed | R1: `string/boost_desc` (`0x7f1100a3`); `string/battery_freezing` (`0x7f11008f`); `string/battery_optimized` (`0x7f110099`); `string/battery_temperature` (`0x7f11009c`); `string/battery_voltage` (`0x7f11009e`) |
| F47 | Clear app cache/data | Clean action → data-reset warning/confirmation | UNKNOWN: Downloaded-media retention, logout, cancellation, database reset | R1: `string/clean_setting_cache_title` (`0x7f110116`); `string/clean_setting_data_title` (`0x7f110119`); `string/clean_setting_dialog_msg` (`0x7f11011b`) |
| F48 | Theme/home decoration | Select system/light/dark/decoration → appearance preference intent | UNKNOWN: Actual selection/default and dynamic color/restart UNKNOWN | R1: `string/app_theme` (`0x7f110074`); `string/setting_system_setting_theme` (`0x7f11054b`); `string/key_setting_theme_dark` (`0x7f1102ee`); `string/key_setting_theme_light` (`0x7f1102ef`); `string/key_setting_home_decoration` (`0x7f1102ea`) |
| F49 | Update/plugin/codec flow | Check update → checking/latest/download/install intent | UNKNOWN: Force vs optional, offline, signature/version validation, plugin failure | R1: `string/setting_dialog_checking_update` (`0x7f11053e`); `string/setting_dialog_already_new_version` (`0x7f11053d`); `string/download_apk_to_upgrade` (`0x7f1101aa`); `string/downloading_codec_plugin` (`0x7f1101ca`); `string/dialog_plugin_fail_tip` (`0x7f110198`) |
| F50 | Feedback/support | Choose issue/details/contact → submit/history/reply intent | UNKNOWN: Rate limit; discarded draft; missing email app; reply notice | R1: `string/feedback_details_hint` (`0x7f110243`); `string/feedback_too_frequent_notice` (`0x7f110247`); `string/unsent_feedback_remind` (`0x7f1106c3`); `string/fail_sending_email` (`0x7f110237`); `string/your_feedback_have_new_reply` (`0x7f11076b`) |
| F51 | About/legal/share | Open about/policy/terms; share action → document/link/version intent | UNKNOWN: Actual document URLs and external application selection | R1: `string/about_dialog_version` (`0x7f110026`); `string/privacy_policy` (`0x7f110473`); `string/terms_of_service_non_translate` (`0x7f1105c9`); `string/drawer_title_share` (`0x7f1101cf`) |
| F52 | Ads/reward gate | Ad/reward prompt → download/ad/report candidate | UNKNOWN: Placement/timing/frequency, dismissal, reward failure, purchased state | R1: `string/watch_ad_to_download` (`0x7f11075a`); `string/mbridge_cm_feedback_dialog_title` (`0x7f11034f`) |
| F53 | VIP entitlement | Entitlement applied → advertised permanent app-ad removal | UNKNOWN: Purchase/restore availability, billing SKU/prices/server check UNKNOWN; website ads excluded by label | R1: `string/vip_licence_message` (`0x7f110734`); `string/vip_note` (`0x7f110735`); `string/vip_fail_launch_google_play` (`0x7f110733`) |
| F54 | Offline file transfer | Transfer action → offline/data-free transfer claim | UNKNOWN: Transport, discovery, pairing, authentication, peer roles UNKNOWN | R1: `string/transfer` (`0x7f11061a`); `string/data_free_hint` (`0x7f110175`); `string/fast_transfer_hint` (`0x7f11023e`) |
| F55 | Torrent plugin | Torrent file → plugin installation prompt intent | UNKNOWN: Tracker/magnet/DHT support and actual transfer UNKNOWN | R1: `string/dialog_bt_plugin_download_tip` (`0x7f110191`) |
| F56 | Platform permissions | Grant/deny media/files/notifications/overlay/usage access → capability prompt | UNKNOWN: Permanent denial, revoked permission, OS-version differences | R1: `string/allow_all_files_access_to_save` (`0x7f11005a`); `string/allow_files_access_to_use_vault` (`0x7f110060`); `string/allow_storage_permission` (`0x7f110063`) |

## 4. State-machine inventory

**All transitions below are UNKNOWN runtime hypotheses.** Only the existence/intent of named states and actions is supported. These are independent modeling boundaries to test, not recovered internal enums. Transitions, guards, timing, retry counts, priority, and automatic recovery require black-box traces. Do not promote an arrow to observed behavior because both endpoint labels exist.

| ID | Machine | Candidate transition/event | Evidence for candidate states/actions | Unconfirmed guard/side effect |
|---|---|---|---|---|
| SM01 | Launch | Uninitialized → language choice → restart/app home | R1: `string/choose_your_language` (`0x7f1100df`); `string/apply_new_language` (`0x7f110079`) | UNKNOWN: First-run sentinel; permission ordering |
| SM02 | Browser | Normal tabs ↔ incognito tabs; new/close/close group | R1: `string/browser_tab_normal` (`0x7f1100a9`); `string/browser_tab_incognito` (`0x7f1100a8`); `string/new_incognito_tab` (`0x7f1103ce`); `string/close_all_tabs` (`0x7f110139`); `string/close_incognito_tabs` (`0x7f11013c`) | UNKNOWN: Cookies/cache/history/storage partition and process restoration |
| SM03 | Search | Idle → searching → results / empty / retryable error | R1: `string/searching` (`0x7f1104c8`); `string/search_no_results_title` (`0x7f1104c5`); `string/net_error_tap_to_retry` (`0x7f1103c6`) | UNKNOWN: Network requests, pagination and debounce |
| SM04 | Resolve | Link supplied → resolving → choose format / no resource / sign-in required | R1: `string/resolve_failed` (`0x7f1104aa`); `string/dialog_title_not_in_detail_page` (`0x7f1101a0`); `string/yt_extract_fail_sign_in` (`0x7f11077d`) | UNKNOWN: Resolver rules, plugin paths, redirect/auth handling |
| SM05 | Task creation | No variant selected → selection error; chosen variant → preparing/size confirmation → waiting | R1: `string/select_format_toast` (`0x7f1104d3`); `string/preparing_to_download` (`0x7f110471`); `string/download_confirming_file_total_size` (`0x7f1101ae`); `string/status_pending` (`0x7f1105a5`) | UNKNOWN: Atomic enqueue, duplicate detection, permission/disk guards |
| SM06 | Download | Waiting → downloading → processing/converting → complete | R1: `string/status_pending` (`0x7f1105a5`); `string/status_downloading` (`0x7f1105a0`); `string/download_creating_file` (`0x7f1101b0`); `string/converting` (`0x7f110162`); `string/status_success` (`0x7f1105a7`) | UNKNOWN: Download/merge/conversion sequence, container finalization |
| SM07 | Download | Active ↔ paused via per-item or all-task controls | R1: `string/status_paused` (`0x7f1105a4`); `string/download_pause_all` (`0x7f1101bd`); `string/download_continue_all` (`0x7f1101af`) | UNKNOWN: Per-item controls unobserved; partial byte retention |
| SM08 | Download | Pending/active → waiting for Wi-Fi / waiting for network / SD removed | R1: `string/status_pending_for_wifi` (`0x7f1105a6`); `string/status_offline_wifi_excuting` (`0x7f1105a3`); `string/status_waiting_for_sdcard` (`0x7f1105a8`) | UNKNOWN: Resume triggers, connectivity classification, task priority |
| SM09 | Download | Active → failure → user retry; failure variants include insufficient space/live video | R1: `string/status_failed` (`0x7f1105a1`); `string/status_failed_no_enough_space` (`0x7f1105a2`); `string/failed_live_video` (`0x7f110239`); `string/button_download_again` (`0x7f1100b4`) | UNKNOWN: Backoff, partial cleanup, replacement vs reuse of task identity |
| SM10 | Download | Any task → delete confirmation → canceled/removed | R1: `string/delete_download_dialog_title` (`0x7f110181`); `string/delete_single_download_tasks_tips` (`0x7f110188`); `string/status_canceled` (`0x7f11059f`) | UNKNOWN: Cancel versus remove record versus erase file |
| SM11 | Playback | Loading → playing / error; quality selection → changed quality / unavailable | R1: `string/video_description_loading` (`0x7f11070d`); `string/music_play_toast` (`0x7f1103b9`); `string/music_play_failed_toast` (`0x7f1103b8`); `string/resolution_fail` (`0x7f1104a9`) | UNKNOWN: Buffering, seek behavior, codec support, end-of-track rules |
| SM12 | Playback | Foreground → floating overlay after Home/Back when enabled | R1: `string/content_permission_dialog` (`0x7f11015c`); `string/setting_floating_window_desc` (`0x7f110544`) | UNKNOWN: Overlay permission, background audio, lifecycle |
| SM13 | Account | Signed out → login → signed in → expired → reauthenticate / sign out | R1: `string/youtube_sign_in` (`0x7f110777`); `string/youtube_sign_out` (`0x7f11077a`); `string/sign_in_expired_tip` (`0x7f110578`) | UNKNOWN: Authentication endpoints, persistence, token expiration |
| SM14 | Vault | No password → password setup; public media → locking → private / failed | R1: `string/vault_password_dialog_set` (`0x7f1106f0`); `string/vault_dialog_outside_locking` (`0x7f1106dc`); `string/vault_locked_successfully` (`0x7f1106ec`); `string/vault_all_locks_failed` (`0x7f1106d9`) | UNKNOWN: File cryptography, password verification, crash atomicity |
| SM15 | Vault | Private → unlock → original path / alternate folder / partial failure | R1: `string/vault_unlock_to_back_up_folder_check` (`0x7f1106f8`); `string/vault_unlock_batch_failed` (`0x7f1106f7`) | UNKNOWN: Original-path mapping, conflict policy, permissions |
| SM16 | Vault recovery | Forgot password → email verification → reset | R1: `string/forget_password` (`0x7f110271`); `string/vault_forget_verify_guide` (`0x7f1106e5`); `string/vault_email_verify_guide_verify` (`0x7f1106e3`) | UNKNOWN: Verification protocol and what happens to encrypted files |
| SM17 | Cleaner | Permission gate → scanning → selection → cleaning → result/no junk | R1: `string/clean_scan_junk_title` (`0x7f110115`); `string/clean_junk_selected` (`0x7f1100f6`); `string/clean_loading` (`0x7f1100f7`); `string/clean_end_no_junk` (`0x7f1100eb`) | UNKNOWN: Scan classification and exact files deleted |
| SM18 | Recovery | Deleted → retained in bin → recover / permanently delete after 30-day claim | R1: `string/recycle_bin` (`0x7f110492`); `string/delete_permanent_days_tip` (`0x7f110185`); `string/recover` (`0x7f11048c`); `string/recovering` (`0x7f110491`) | UNKNOWN: Eligibility, timer, reference-only history vs retained bytes |
| SM19 | Feedback | Draft → confirm send → sent/rate limited; exit → discard prompt | R1: `string/send_feedback_ask` (`0x7f1104db`); `string/feedback_too_frequent_notice` (`0x7f110247`); `string/give_up_feedback_ask` (`0x7f110288`) | UNKNOWN: Payload, length limits, upload/reply delivery |
| SM20 | Update | Check → checking → latest / update available → download → install / fail | R1: `string/setting_dialog_checking_update` (`0x7f11053e`); `string/setting_dialog_already_new_version` (`0x7f11053d`); `string/download_apk_to_upgrade` (`0x7f1101aa`); `string/installation_failed_try_again_later` (`0x7f1102cf`) | UNKNOWN: Force-update block, signatures, distribution host |

## 5. Settings and persistence

The following keys are **confirmed XML declarations**, not proof of the actual preference store, key type at rest, or effective default after runtime overrides. `true`/`false` means a literal XML boolean default. A preference row may be a navigation action rather than persisted data. Custom preference classes can change behavior.

| ID/source | Key or resource reference | Declared control/default | UNKNOWN |
|---|---|---|---|
| X1:L6 | `setting_download_path` | DyPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X1:L11 | `setting_max_download_task` | DyPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X1:L17 | `setting_speed_limit` | DyPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X1:L24 | `setting_enable_download_via_mobile_data` | SettingSwitchPreference; default true | Effective value, persistence file, mutations, restart survival |
| X2:L14 | `setting_setting_channel_download` | SettingSwitchPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X2:L20 | `setting_setting_channel_download_complete` | SettingSwitchPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X2:L36 | `setting_setting_channel_push` | SettingSwitchPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X2:L43 | `setting_setting_channel_upgrade` | SettingSwitchPreference; default UNKNOWN (unspecified); visibility explicitly false | Effective value, persistence file, mutations, restart survival |
| X2:L49 | `setting_setting_channel_cleaner` | SettingSwitchPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X2:L56 | `setting_show_music_tools_bar` | SettingSwitchPreference; default true | Effective value, persistence file, mutations, restart survival |
| X3:L8 | `setting_enable_window_play` | SettingSwitchPreference; default false | Effective value, persistence file, mutations, restart survival |
| X3:L15 | `setting_experiments_music_locker` | SettingSwitchPreference; default true | Effective value, persistence file, mutations, restart survival |
| X3:L22 | `setting_wifi_autoplay` | SettingSwitchPreference; default false | Effective value, persistence file, mutations, restart survival |
| X4:L3 | `setting_screen` | PreferenceScreen; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L14 | `download_settings` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L20 | `setting_enable_push` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L27 | `setting_night_mode` | SettingCompatSvgPreference; default false | Effective value, persistence file, mutations, restart survival |
| X4:L39 | `recover_deleted_files_settings` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L45 | `whatsapp_status_saver` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L51 | `vault_settings` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L64 | `clean_junk` | SettingSummaryIconPreference; default false | Effective value, persistence file, mutations, restart survival |
| X4:L70 | `clean_boost` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L76 | `clean_battery_saver` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L82 | `clean_large_files` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L89 | `clean_whatsapp` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L95 | `photo_clean` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L101 | `clean_app_uninstaller` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L113 | `setting_account` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L119 | `setting_language_of_snaptube` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L125 | `setting_feedback` | SettingSummaryIconPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L131 | `setting_share_st` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X4:L137 | `setting_about` | SettingCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X5:L13 | `setting_system_setting_theme [via @0x7f1102ed]` | SettingSelectCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X5:L18 | `setting_theme_light [via @0x7f1102ef]` | SettingSelectCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X5:L23 | `setting_theme_dark [via @0x7f1102ee]` | SettingSelectCompatSvgPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X5:L28 | `setting_home_decoration_divider [via @0x7f1102eb]` | SettingPreferenceCategory; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X5:L34 | `setting_home_title [via @0x7f1102ec]` | SettingPreferenceCategory; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |
| X5:L39 | `setting_home_decoration [via @0x7f1102ea]` | SettingSwitchPreference; default UNKNOWN (unspecified) | Effective value, persistence file, mutations, restart survival |

### Persistence contract and layout

| ID | Finding / boundary | Evidence | Unconfirmed details |
|---|---|---|---|
| P01 | Package namespace is `com.snaptube.premium`; application declares backup disabled and legacy external-storage requests | M1:L154 application attributes; B1 | Actual data root, installed UID, scoped-storage behavior and backup behavior UNKNOWN |
| P02 | Sharing authority `com.snaptube.premium.fileprovider`; provider metadata references X6 | M1:L2850–2855 | Which URIs are emitted and granted to other apps UNKNOWN |
| P03 | FileProvider roots are named `files`, `external_files`, `root`, each with relative `.` | X6:L5,L8,L11 | These do not identify download/vault/database paths or authorize copying this broad sharing policy |
| P04 | Private download folder warning describes uninstall loss and limited cross-app access | R1: `download_folder_is_private_description` (`0x7f1101b4`) | Actual Android-version behavior, chosen destination and MediaStore visibility UNKNOWN |
| P05 | `libmmkv.so` exists in both ABI directories | Z1: `lib/arm64-v8a/libmmkv.so`, `lib/armeabi-v7a/libmmkv.so` | Actual use of MMKV, file names, schemas, encryption and keys UNKNOWN; library presence is not a persistence-layout observation |
| P06 | Search/watch history, bookmarks, queue, playlist, settings and vault have resource references | F04,F07,F17,F26,F31,F34,F39–F42 | SQLite/Room/protobuf/JSON/MMKV/SharedPreferences choice, tables, indexes, versioning, retention and migrations UNKNOWN |
| P07 | Music tag editing is described | F33 | ID3/MP4 tags, artwork embedding and write atomicity UNKNOWN |
| P08 | Clipboard/incognito/account/vault features create privacy-sensitive persistence questions | F08,F11,F34,F40 | Cookies, sessions, credential storage, incognito deletion, password hashes, vault ciphertext and thumbnails UNKNOWN |

No device private-directory listing, database file, preference snapshot, output media file, temporary file, or persistence diff was obtained. A compatible clone should use its own storage schema unless a future migration/import requirement is explicitly evidenced.

## 6. File formats, Android interfaces and network protocols

### Declared media and exchange formats

| ID | Evidence-backed declaration | Evidence | UNKNOWN |
|---|---|---|---|
| IO01 | Classic MP3 and fast M4A labels; 160K/320K and 128K descriptions | F14 | Actual MP3/AAC codec profiles, bitrate units/mode, sample rates, channels, tags, containers and conversion quality |
| IO02 | Resolution descriptions from 144p through 4K | F15 | Width/height, FPS, codec, stream muxing, adaptive formats and availability per source; MP4 as universal output is not confirmed |
| IO03 | Android content-URI media preview accepts `video/*` and `audio/*` | M1:L509, `LocalMediaPreviewActivity` intent filter | Actual playable codecs, URI lifetime, seekability and external playback handoff |
| IO04 | Shared-text/image entry exists | M1:L583, `ActionSendDispatchActivity`, SEND filter `text/plain`, `image/*` | EXTRA_TEXT/EXTRA_STREAM schema, parsing and multiple-item behavior |
| IO05 | Media vault import declares video/audio/image sharing | M1:L2693, `LockFromSendActivity`, SEND and SEND_MULTIPLE filters | Actual accepted image/media formats, duplicate and mixed-type handling |
| IO06 | Image preview declares image content-URI handling | M1:L2792, `ImagePreviewActivity` | Decoders, animation/EXIF support, maximum dimensions |
| IO07 | APK download/install/update labels and install permission exist | F49; B1 `REQUEST_INSTALL_PACKAGES` | APK verification, split packages, update origin and OS install results |
| IO08 | Torrent/plugin prompt exists | F55 | `.torrent` parsing, magnet support, BitTorrent transport, trackers, DHT and peer exchange |
| IO09 | Subtitles/CC selection activity and labels exist | M1:L2922 `SubtitleChoiceActivity`; F30 | SRT/VTT/TTML/ASS support, encodings, sidecar naming and offline subtitle downloads |
| IO10 | ZIP/APK, JSON, compiled Android resources and native ELF members are packaging formats | Z1; A1; X1–X7 | These are application-package formats, not evidence of user export/import formats |

### Network evidence and unknown protocol contract

**Captured requests: zero.** No method/path/header/body/status/timing sequence, TLS session, DNS response, WebSocket exchange, range request, or output-media transport was observed. Network capability or a URL literal must not be treated as a captured request.

| ID | Confirmed declaration | Evidence | UNKNOWN runtime behavior |
|---|---|---|---|
| N01 | INTERNET/network/Wi-Fi-state permissions | B1/M1 | Actual connections, background network use, retries and offline behavior |
| N02 | Release network policy permits cleartext and declares system trust anchors | X7:L3–5; M1:L154 | Actual HTTP/HTTPS use, TLS versions, custom trust/pinning and hostname checks |
| N03 | Bundled site records contain HTTP and HTTPS navigation URLs | A1; appendix C | Current availability, redirects, extractor support, media/API endpoints |
| N04 | Bundled icon URL fields include `http://img-app.thejeu.com/image/website-icon/...` | A1: entries 0–2 `largeIconUrl`/`smallIconUrl` | Whether icons are fetched at runtime; URLs/assets must not be copied into the clone |
| N05 | Package contains Google Cronet-related declaration and libraries/SDK metadata | R1 `string/CronetProviderClassName` (`0x7f110002`); Z1 `play-services-cronet.properties` | Actual HTTP/1.1, HTTP/2, HTTP/3/QUIC use UNKNOWN; library presence does not prove protocol use |
| N06 | Firebase messaging, analytics and third-party ad components are declared | M1 `FirebaseMessagingService`, `AppMeasurementService`, ad activity inventory; Z1 properties files | Endpoints, schemas, event names, IDs and any active telemetry |
| N07 | External offline-transfer labels exist | F54 | Bluetooth/Wi-Fi Direct/local TCP/HTTP discovery/ports/authentication/serialization |
| N08 | App/deep-link URI filters exist | M1 `LinkHandleActivity`, `SpeedDialActivity`, `CreditsActivity` | Exact route grammar, parameter names and precedence; intent dispatch is not network traffic |
| N09 | Sign-in and private-video prompts exist | F34,F35 | OAuth/OIDC/SAML/cookie choice, auth endpoints, refresh/revocation and signed-media resolution |
| N10 | Media download and progress labels exist | F16–F22 | GET/POST, Range/206, HEAD size probes, segmented downloads, HLS/DASH, manifests, compression, proxy/CDN and cache behavior |

No backend cloning recipe or server API schema is confirmed. Do not implement guessed endpoints as requirements. Use independent service integrations only after documenting the required externally observable contract.

### Declared deep-link/input routes

The following are manifest route declarations, not successfully exercised inputs. Combine Android intent-filter fields according to Android matching rules; the listing below does not infer wildcard or path behavior beyond recorded fields.

- M1:L329 `com.snaptube.premium.sites.SpeedDialActivity`: `app`, `/speeddial`. Runtime dispatch/results UNKNOWN.
- M1:L412 `com.snaptube.premium.activity.CreditsActivity`: `app`, `/credits`. Runtime dispatch/results UNKNOWN.
- M1:L629 `com.snaptube.linkhook.LinkHandleActivity`: `https`, `www.thedylink.com`, `snaptube`, `deeplink`, `http`, `m.fbwat.ch`, `www.fbwat.ch`, `fb.watch`, `m.fb.watch`, `www.fb.watch`, `www.facebook.com`, `/stories/collab`, `m.facebook.com`, `/mobile-redirect/login`, `/donate`, `/events`, `/fundraisers`, `/groups`, `/group_subfeed/.*`, `/recommendations`, `/messenger_kids/redirect/invite`, `/messenger_kids`, `/privacy/checkup`, `/mediaplaylist`, `/ads/experience/confirmation`, `/free_suite_ads/live/`, `/free_suite_ads/stories/`, `/free_suite_ads/offers/`, `/free_suite_ads/groups/`, `/fanning_send_page_invite`, `/marketing_dl_facebook/recommendations_hub`, `/marketing_dl_facebook/mp_seller_listings`, `/marketing_dl_facebook/page_surface`, `/marketing_dl_facebook/poe_create`, `/marketing_dl_facebook/live_shopping`, `/free_suite_ads/inbox/`, `/free_suite_ads/choose_cta/`, `/free_suite_ads/create_post/get_messages`, `/loyalty_otp/magic_link`, `www.alpha.facebook.com`, `www.beta.facebook.com`, `/watch`, `/storiescomposerforadscampaign`, `/watch/channel`, `/events/creation`, `/movies`, `/loyalty_otp/magic_link/`, `/pages/create/`, `/pages/creation/`, `/pages/place_claim/redirect_email_invite`, `/safetycheck`, `/crisisresponse`, `/xdl/approve`, `/private_sharing/home_view`, `/location_history`, `/place_curation`, `/dating`, `/local_business_discovery`, `/business_nearby`, `/supportsmallbusinessONP/groups`, `/gameshow_invite`, `facebook.com`, `/.*/subscribe`, `fb.com`, `/book/`, `/covidsupport`, `/coronavirus_info/request_offer_help`, `/saved/list`, `/topic/request/`, `/carrier_wifi/`, `/avatars_create`, `/local/communities`, `/neighborhoods`, `/wifi_profile/`, `/pages/whatsapp/`, `/page/whatsapp/verification/`, `/page/whatsapp/linking/`, `/page_admin_completion_meter`, `/transfer_your_information/redirect/`, `/tyi/mobile/redirect/`, `www.fb.me`, `fb.me`, `www.fb.audio`, `fb.audio`, `wallets.facebook.com`, `www.wallets.facebook.com`, `m.wallets.facebook.com`, `wallets.fb.com`, `www.wallets.fb.com`, `m.wallets.fb.com`, `www.m.me`, `m.me`, `/gaming/`, `/order_food`, `/orderfood`, `/page_select_cta/`, `/page_config_cta/`, `/custom_cta/mobile_admin/destination_types/`, `/qr`, `/coronavirus_info`, `/emotional_health`, `/biz_info_center`, `/business_resources`, `/coronavirus_business_info`, `/deserve_to_be_found`, `/discovery/hub/.*`, `/votinginformationcenter`, `/votinginfocenter`, `/voyager`, `/business_economic_relief`, `/facebook_pay`, `/accountquality`, `/ar/commerce/try`, `/mobile_center`, `/premium_content`, `/communityexplore/.*`, `/SoutenonsLesBonnesIdees`, `/VerdientGefundenZuWerden`, `/fb_shop_referral`, `/fb_shop_leave_review`, `/fantasy_games`, `/hub_order_details`, `/orders_hub`, `/app_direct_install/`, `/childhood_vaccines`, `/fb_mini_apps`, `/iw/`, `/fx_cal/fb`, `/inter_app/redirect`, `/acredirect`, `instagram.com`, `www.instagram.com`, `applink.instagram.com`, `familycenter.instagram.com`, `call.instagram.com`, `ig.me`, `app-va.tiktokv.com`, `/redirect`, `/v/`, `/V/`, `/live/`, `/h5/share/usr/`, `/h5/share/tag/`, `/h5/share/music/`, `m.tiktok.com`, `t.tiktok.com`, `/H5/share/`, `/i18n/share/music/`, `/i18n/share/video/`, `/i18n/share/challenge/`, `/i18n/share/user/`, `/share/stickers/detail/`, `/share/live/`, `/share/game/`, `/playlist-music/`, `www.tiktok.com`, `us.tiktok.com`, `www.tiktok.in`, `/tag/`, `/music/`, `/sticker/`, `/share/tag/`, `/share/music/`, `/share/sticker/`, `/share/video/`, `/share/user/`, `/share/challenge/`, `/messages/`, `/t/`, `/search/campaign/`, `/question/`, `/discover/`, `/revenue/subscription/invitation`, `/ug/ads/landing/`, `vm.tiktok.com`, `vt.tiktok.com`, `link.e.tiktok.com`, `/uni/`, `oec-api.tiktokv.com`, `youtube.com`, `www.youtube.com`, `m.youtube.com`, `youtu.be`, `share.getsnap.link`, `/video`, `/campaigns`, `getsnap.link`, `snap`, `www.snaptubeapp.com`. Runtime dispatch/results UNKNOWN.

## 7. Declared errors and boundary behaviors

These are diagnostic **intent**, not observed trigger-to-message mappings. User text below is paraphrased; the citation gives the original resource. All exact triggers, retry timing, blocking severity, rollback, button arrangement, and telemetry are UNKNOWN. SDK-only diagnostics are not presumed app UI.

| ID | Candidate trigger | Declared response intent | Evidence | Unresolved behavior |
|---|---|---|---|---|
| E01 | Network unavailable/request failure | Check connection and retry | R1: `string/net_error_tap_to_retry` (`0x7f1103c6`); `string/network_error` (`0x7f1103c9`) | UNKNOWN: Offline cache and auto-retry/backoff |
| E02 | Other operation failure | Generic failure with tap-to-retry intent | R1: `string/other_error_tap_to_retry` (`0x7f110416`) | UNKNOWN: Which operations and retry idempotency |
| E03 | Missing resource/invalid URL | Valid-link prompt or resolver failure | R1: `string/please_enter_a_valid_download_link` (`0x7f110467`); `string/resolve_failed` (`0x7f1104aa`) | UNKNOWN: Allowed schemes; rejected versus retried links |
| E04 | No video detail/resource | Ask to choose/play video first | R1: `string/dialog_message_not_in_detail_page` (`0x7f110193`); `string/dialog_message_wait_for_video_tag` (`0x7f110194`) | UNKNOWN: Exact detector/disabled-download criteria |
| E05 | Live media download/playback | Unsupported live-video diagnostic | R1: `string/live_download_fail_reason` (`0x7f110314`); `string/play_live_video_toast` (`0x7f110446`) | UNKNOWN: All live sources vs selected flows; no runtime live test |
| E06 | Unavailable/private/restricted media | Sign-in prompt may be shown | R1: `string/yt_extract_fail_sign_in` (`0x7f11077d`); `string/sign_in_required_tip` (`0x7f110579`); `string/sign_in_expired_tip` (`0x7f110578`) | UNKNOWN: Private/age/region/deleted distinctions |
| E07 | Disk full/conversion shortage | Insufficient storage or conversion space diagnostic | R1: `string/status_failed_no_enough_space` (`0x7f1105a2`); `string/convert_media_file_warning` (`0x7f110161`) | UNKNOWN: Required reserve, partially written file deletion |
| E08 | Missing/unavailable destination/card | Path error, SD-removed status, card-save diagnostic | R1: `string/path_error_alert_message` (`0x7f110426`); `string/status_waiting_for_sdcard` (`0x7f1105a8`); `string/media_or_file_error` (`0x7f110360`) | UNKNOWN: Fallback, retry, queue blocking, notification |
| E09 | Unsupported/missing local media | File not found/format not supported/open failure | R1: `string/error_msg_file_not_exists` (`0x7f1101f1`); `string/error_msg_format_not_supported` (`0x7f1101f2`); `string/open_resource_failed` (`0x7f110411`) | UNKNOWN: Codec failures versus stale database references |
| E10 | No browser/video-preview/email handler | Missing external app diagnostic | R1: `string/no_browser` (`0x7f1103d6`); `string/error_no_video_activity` (`0x7f1101f3`); `string/fail_sending_email` (`0x7f110237`) | UNKNOWN: Intent fallback and cancel behavior |
| E11 | Empty folder name/create failure | Ask for name or report failed folder creation | R1: `string/toast_not_input_foldername` (`0x7f110608`); `string/toast_addfolder_failed` (`0x7f1105fe`) | UNKNOWN: Forbidden characters, duplicate names, filesystem permissions |
| E12 | Selection/media limits | Max-selection/mixed image-video diagnostics | R1: `string/error_over_count_default` (`0x7f1101f5`); `string/error_type_conflict` (`0x7f1101f9`); `string/error_over_original_size` (`0x7f1101f7`) | UNKNOWN: Limit values and whether resources belong only to embedded picker |
| E13 | Delete/recover operation failure | Retry-later intent | R1: `string/delete_failed_try_again_later` (`0x7f110182`); `string/recover_failed_try_again_later` (`0x7f11048e`) | UNKNOWN: Atomicity and per-file result handling |
| E14 | Batch enqueue partially fails | Counts of successful and failed tasks | R1: `string/trash_download_some_failed` (`0x7f11061f`); `string/trash_download_all_failed` (`0x7f11061e`) | UNKNOWN: Ordering, duplicate causes, retry only failed items |
| E15 | Vault lock fails | Separate access/space/missing-original diagnostics | R1: `string/vault_lock_failed_no_access` (`0x7f1106e8`); `string/vault_lock_failed_no_space` (`0x7f1106e9`); `string/vault_lock_failed_not_exist` (`0x7f1106ea`) | UNKNOWN: Rollback, source preservation, partial encryption |
| E16 | Vault unlock partially fails | Counts of unlocked and failed items | R1: `string/vault_unlock_batch_failed` (`0x7f1106f7`) | UNKNOWN: Failure isolation and reattempt behavior |
| E17 | Vault original restore path unavailable | Ask about alternate folder | R1: `string/vault_unlock_to_back_up_folder_check` (`0x7f1106f8`) | UNKNOWN: Alternate path name and conflict handling |
| E18 | Playback/caption/quality failure | Playback failure/no captions/cannot switch quality | R1: `string/music_play_failed_toast` (`0x7f1103b8`); `string/no_captions_prompt` (`0x7f1103d7`); `string/resolution_fail` (`0x7f1104a9`) | UNKNOWN: Resume previous stream/selection, player state |
| E19 | Read/save media metadata failure | File-info read/write diagnostics | R1: `string/read_music_meta_failed` (`0x7f110486`); `string/save_music_info_failed` (`0x7f1104b1`) | UNKNOWN: Partial tag write rollback |
| E20 | Playlist queue full | Queue-limit diagnostic | R1: `string/play_queue_full_toast` (`0x7f11044b`) | UNKNOWN: Numeric cap and eviction rules |
| E21 | Plugin/update/install failure | Retry update/download/install prompt | R1: `string/dialog_plugin_fail_tip` (`0x7f110198`); `string/setting_toast_update_failed` (`0x7f11054c`); `string/installation_failed_try_again_later` (`0x7f1102cf`) | UNKNOWN: Signature mismatch and offline distinctions |
| E22 | Feedback too frequent/unsent draft | Rate-limit or discard confirmation | R1: `string/feedback_too_frequent_notice` (`0x7f110247`); `string/unsent_feedback_remind` (`0x7f1106c3`) | UNKNOWN: Throttle duration, draft persistence |
| E23 | Debug-enabled environment | Exit diagnostic is bundled | R1: `string/debug_not_allowed` (`0x7f110177`) | UNKNOWN: Whether this guard is enabled or reachable |

## 8. Required observations before implementation can claim parity

The following are evidence gaps, not new Snaptube requirements. Each is grounded in the corresponding declared feature or absent runtime record. Use controlled media owned by the tester and a selected test environment. Do not use real credentials or private files as test fixtures.

| Gap | Probe / evidence to retain | Open question | Related evidence |
|---|---|---|---|
| U01 | Fresh install and first launch, permission denial/grant, relaunch; timestamped screens/action trace | Onboarding, navigation and effective defaults UNKNOWN | REA-D2; F01,F56; X1–X5 |
| U02 | Visit every reachable screen/dialog and each loading/empty/content/error variant | Exhaustive screen/feature reachability and feature flags UNKNOWN | Appendix A; U0 |
| U03 | Search with empty/whitespace/Unicode/long input and all filter combinations | Input limits, boundaries, paging and history behavior UNKNOWN | F05–F07 |
| U04 | Browser tabs, Back/Home, process recreation, incognito browsing, shared/clipboard/deep links | Browser state machine, URI parsing and isolation UNKNOWN | F08–F12; M1 routes |
| U05 | Controlled short audio/video; enumerate choices; download variants; inspect resulting files | Codec/container/resolution/bitrate/metadata and output naming UNKNOWN | F13–F16; IO01–IO02 |
| U06 | Bounded network capture during search/resolve/download/login-free flows | All wire protocols, request/response fields, transport errors UNKNOWN | N01–N10; U0 |
| U07 | Pause/resume/retry/delete, concurrent tasks, connectivity change, low storage and card removal in a disposable environment | Task guards, crash consistency, resume protocol and cleanup UNKNOWN | SM05–SM10; E07–E08 |
| U08 | Local library/playback/seek/captions/speed/queue/background/audio focus tests | Player machine and supported media UNKNOWN | F23–F33 |
| U09 | Vault import/unlock, wrong password, recovery and process restart with disposable files | Password constraints, authentication, cryptography and file restoration UNKNOWN | F39–F42; E15–E17 |
| U10 | Before/after file and database metadata snapshots in authorized app storage | Exact persistence layout/schema/versioning UNKNOWN | P01–P08 |
| U11 | Restore/delete eligible files, mock expiry, clear-data confirmation | Recycle-bin semantics and retention UNKNOWN | F25–F26,F47 |
| U12 | Test-only account and explicit sign-in scope; expired session and logout | Auth wire/storage and account feature behavior UNKNOWN | F34–F37; N09 |
| U13 | Cleaner/boost/battery with disposable files, dry metadata observation first | Selection rules, destructive effects and optimization effects UNKNOWN | F43–F47 |
| U14 | Inspect support, ads/reward, VIP, transfer, torrent/update screens without purchasing or installing extra apps | Legacy/reachable/optional/external feature distinctions UNKNOWN | F49–F55 |
| U15 | Locale/RTL/theme/accessibility, background restrictions, Android 21 vs 35+ | Cross-version parity and UI geometry UNKNOWN | B1,A2,F01,F48 |

A useful runtime evidence record must identify APK digest, device/OS, locale, account/permissions/network conditions, initial state, exact action/input, screen result, output file digest/metadata where relevant, captured request ordinal where relevant, and uncertainty. Redact credentials. Keep failure/empty cases as first-class observations. A screenshot alone does not establish a network protocol or persistence schema.

## Appendix A. Complete manifest activity/alias inventory

This inventories **all activity and activity-alias declarations parsed from M1**, including SDK, debug, ad and routing components. It is not a list of confirmed screens: one activity can host many states; some activities show no UI or may be disabled/unreachable. Activity names are locators only. Every row has **UNKNOWN runtime reachability, screen contents and transitions**. Main/legacy aliases may resolve to the same screen. See M1 for full filter/enabled/exported declarations.

| M1 XML line | Kind | Component evidence locator | Runtime screen/state |
|---|---|---|---|
| 202 | activity | `com.snaptube.premium.activity.SimpleInterstitialAdActivity` | UNKNOWN |
| 208 | activity | `com.snaptube.premium.guide.launch.LaunchLanguageSettingActivity` | UNKNOWN |
| 215 | activity | `com.snaptube.premium.activity.ExploreActivity` | UNKNOWN |
| 279 | activity-alias | `com.snaptube.premium.activity.MainExploreAlias` | UNKNOWN |
| 298 | activity | `com.snaptube.premium.activity.OldVersionExploreActivity` | UNKNOWN |
| 306 | activity-alias | `com.snaptube.premium.activity.OldVersionExploreAlias` | UNKNOWN |
| 324 | activity | `com.snaptube.premium.activity.ThemeChangeActivity` | UNKNOWN |
| 329 | activity | `com.snaptube.premium.sites.SpeedDialActivity` | UNKNOWN |
| 345 | activity | `com.snaptube.premium.sites.BookmarkActivity` | UNKNOWN |
| 351 | activity | `com.snaptube.premium.search.MixedSearchActivity` | UNKNOWN |
| 364 | activity | `com.snaptube.premium.activity.VideoWebViewActivity` | UNKNOWN |
| 371 | activity | `com.snaptube.premium.utils.install.ui.InstallActivity` | UNKNOWN |
| 378 | activity | `com.snaptube.premium.hybrid.HybridWebViewActivity` | UNKNOWN |
| 385 | activity | `com.snaptube.premium.activity.YoutubeVideoWebViewActivity` | UNKNOWN |
| 393 | activity | `com.snaptube.premium.activity.LandingActivity` | UNKNOWN |
| 399 | activity | `com.snaptube.premium.activity.ZendeskPushActivity` | UNKNOWN |
| 407 | activity | `com.snaptube.premium.activity.CleanSettingActivity` | UNKNOWN |
| 412 | activity | `com.snaptube.premium.activity.CreditsActivity` | UNKNOWN |
| 429 | activity | `com.snaptube.premium.activity.DragonActivity` | UNKNOWN |
| 436 | activity | `com.snaptube.premium.activity.ChooseDownloadPathActivity` | UNKNOWN |
| 441 | activity | `com.snaptube.premium.activity.MultiSelectActivity` | UNKNOWN |
| 458 | activity | `com.snaptube.premium.activity.CommonMultiTabActivity` | UNKNOWN |
| 474 | activity | `com.snaptube.premium.activity.CommonMixedListActivity` | UNKNOWN |
| 491 | activity | `com.snaptube.premium.activity.VideoPlaybackActivity` | UNKNOWN |
| 502 | activity | `com.snaptube.premium.activity.VideoPlaybackActivityTransTheme` | UNKNOWN |
| 509 | activity | `com.snaptube.premium.preview.audio.LocalMediaPreviewActivity` | UNKNOWN |
| 527 | activity | `com.snaptube.premium.activity.PlayerGuideActivity` | UNKNOWN |
| 531 | activity | `com.snaptube.premium.activity.InstallGuideOverlayActivity` | UNKNOWN |
| 538 | activity | `com.snaptube.premium.activity.GPInstallTipActivity` | UNKNOWN |
| 546 | activity | `com.snaptube.premium.activity.YouTubeLoginActivity` | UNKNOWN |
| 553 | activity | `com.snaptube.premium.activity.ChooseFormatActivity` | UNKNOWN |
| 563 | activity | `com.snaptube.premium.ClipMonitor.ClipMonitorDownloadActivity` | UNKNOWN |
| 573 | activity | `com.snaptube.premium.ads.splash.RewardSplashAdActivity` | UNKNOWN |
| 583 | activity | `com.snaptube.premium.activity.ActionSendDispatchActivity` | UNKNOWN |
| 602 | activity | `com.snaptube.premium.webview.tab.WebTabsActivity` | UNKNOWN |
| 608 | activity | `com.snaptube.premium.whatsapp.WhatsAppStatusActivity` | UNKNOWN |
| 614 | activity | `com.snaptube.premium.whatsapp.gallery.GalleryActivity` | UNKNOWN |
| 620 | activity | `com.snaptube.premium.activity.DeepLinkActivity` | UNKNOWN |
| 629 | activity-alias | `com.snaptube.linkhook.LinkHandleActivity` | UNKNOWN |
| 2544 | activity | `com.snaptube.premium.dialog.WindowPermissionActivity` | UNKNOWN |
| 2550 | activity | `com.snaptube.premium.activity.CleanActivity` | UNKNOWN |
| 2562 | activity | `com.snaptube.premium.activity.VaultActivity` | UNKNOWN |
| 2567 | activity | `com.dayuwuxian.clean.ui.base.CleanBaseActivity` | UNKNOWN |
| 2573 | activity | `com.snaptube.premium.activity.PhoneBoostActivity` | UNKNOWN |
| 2586 | activity | `com.snaptube.premium.activity.PhoneBoostInsideActivity` | UNKNOWN |
| 2598 | activity | `com.snaptube.premium.activity.PhoneBoostJumpActivity` | UNKNOWN |
| 2611 | activity | `com.snaptube.premium.activity.OuterScanActivity` | UNKNOWN |
| 2627 | activity | `com.snaptube.premium.activity.InsideScanActivity` | UNKNOWN |
| 2633 | activity | `com.snaptube.premium.activity.BatteryCleanActivity` | UNKNOWN |
| 2648 | activity | `com.snaptube.premium.activity.ScanAppJunkFinishActivity` | UNKNOWN |
| 2657 | activity | `com.snaptube.premium.activity.CleanAdRedirectActivity` | UNKNOWN |
| 2665 | activity | `com.snaptube.premium.activity.CleanSplashAdActivity` | UNKNOWN |
| 2673 | activity | `com.dayuwuxian.clean.ui.permission.GuidePermissionActivity` | UNKNOWN |
| 2678 | activity | `com.snaptube.premium.webview.common.CommonWebActivity` | UNKNOWN |
| 2685 | activity | `com.dayuwuxian.clean.ui.base.AppUninstallPopupActivity` | UNKNOWN |
| 2693 | activity | `com.snaptube.premium.activity.LockFromSendActivity` | UNKNOWN |
| 2721 | activity | `com.snaptube.premium.activity.LockFromInsideActivity` | UNKNOWN |
| 2728 | activity | `com.snaptube.premium.activity.SingleVaultActivity` | UNKNOWN |
| 2740 | activity | `com.snaptube.premium.log.report.LogReportActivity` | UNKNOWN |
| 2750 | activity | `com.snaptube.premium.selfupgrade.force.ForceUpdateActivity` | UNKNOWN |
| 2756 | activity | `com.snaptube.premium.selfupgrade.normal.NormalUpdateActivity` | UNKNOWN |
| 2762 | activity | `com.snaptube.premium.selfupgrade.InstallNewPackageActivity` | UNKNOWN |
| 2768 | activity | `com.snaptube.premium.search.local.LocalSearchActivity` | UNKNOWN |
| 2775 | activity | `com.snaptube.premium.search.local.VaultLocalSearchActivity` | UNKNOWN |
| 2782 | activity | `com.snaptube.premium.user.activity.MeAboutActivity` | UNKNOWN |
| 2787 | activity | `com.snaptube.premium.user.activity.MePoliciesActivity` | UNKNOWN |
| 2792 | activity | `com.snaptube.premium.vault.ui.ImagePreviewActivity` | UNKNOWN |
| 2816 | activity | `com.snaptube.premium.vault.ui.ImageChooseActivity` | UNKNOWN |
| 2821 | activity | `com.snaptube.premium.vault.ui.ImageChooseLandingActivity` | UNKNOWN |
| 2890 | activity | `com.snaptube.premium.activity.SwitchStorageActivity` | UNKNOWN |
| 2896 | activity | `com.snaptube.premium.activity.DownloadDialogWrapperActivity` | UNKNOWN |
| 2902 | activity | `com.snaptube.premium.activity.ExternalDownloadDialogWrapperActivity` | UNKNOWN |
| 2911 | activity | `com.snaptube.premium.activity.ForegroundAppActivity` | UNKNOWN |
| 2917 | activity | `com.snaptube.plugin.extension.chooseformat.SingleAllFormatActivity` | UNKNOWN |
| 2922 | activity | `com.snaptube.plugin.extension.chooseformat.subtitles.SubtitleChoiceActivity` | UNKNOWN |
| 2927 | activity | `com.snaptube.plugin.extension.chooseformat.ExternalYoutubeAllFormatActivity` | UNKNOWN |
| 2936 | activity | `com.snaptube.premium.activity.BroadcastDeliverActivity` | UNKNOWN |
| 2939 | activity | `com.snaptube.premium.activity.ServiceDeliverActivity` | UNKNOWN |
| 2942 | activity | `com.snaptube.premium.home.social.SocialGuideAdActivity` | UNKNOWN |
| 3057 | activity | `com.dayuwuxian.clean.ui.SettingsGuideActivity` | UNKNOWN |
| 3060 | activity | `com.dayuwuxian.clean.base.CleanDetailActivity` | UNKNOWN |
| 3065 | activity | `com.dayuwuxian.clean.base.PhotoCleanDetailActivity` | UNKNOWN |
| 3083 | activity | `com.snaptube.ads.activity.SplashAdActivity` | UNKNOWN |
| 3090 | activity | `com.snaptube.ads.AdsBrowser` | UNKNOWN |
| 3094 | activity | `com.snaptube.ads.feedback.newui.AdFeedbackActivity` | UNKNOWN |
| 3099 | activity | `com.snaptube.ads.mraid.AdsHybridActivity` | UNKNOWN |
| 3123 | activity | `com.dayuwuxian.safebox.ui.base.BaseSafeBoxActivity` | UNKNOWN |
| 3126 | activity | `com.wandoujia.zendesk.ZendeskActivity` | UNKNOWN |
| 3134 | activity | `com.wandoujia.zendesk.imagechoice.ZendeskFileChooseActivity` | UNKNOWN |
| 3139 | activity | `com.wandoujia.zendesk.imagechoice.ZendeskImagePreviewActivity` | UNKNOWN |
| 3158 | activity | `com.snaptube.ad.test.suit.MediationTestSuitActivity` | UNKNOWN |
| 3163 | activity | `com.snaptube.ad.test.suit.WaterfallEditActivity` | UNKNOWN |
| 3168 | activity | `com.snaptube.ad.test.suit.FrequencyTestSuitActivity` | UNKNOWN |
| 3203 | activity | `com.zhihu.matisse.ui.MatisseActivity` | UNKNOWN |
| 3204 | activity | `com.zhihu.matisse.ui.MatisseActionActivity` | UNKNOWN |
| 3205 | activity | `com.zhihu.matisse.internal.ui.AlbumPreviewActivity` | UNKNOWN |
| 3210 | activity | `com.zhihu.matisse.internal.ui.SelectedPreviewActivity` | UNKNOWN |
| 3284 | activity | `com.google.android.gms.auth.api.signin.internal.SignInHubActivity` | UNKNOWN |
| 3299 | activity | `com.inmobi.ads.rendering.InMobiAdActivity` | UNKNOWN |
| 3304 | activity | `com.inmobi.ads.rendering.InMobiInAppBrowserActivity` | UNKNOWN |
| 3309 | activity | `com.google.android.gms.common.api.GoogleApiActivity` | UNKNOWN |
| 3417 | activity | `com.vungle.ads.internal.ui.VungleActivity` | UNKNOWN |
| 3432 | activity | `com.sensorsdata.analytics.android.sdk.dialog.SchemeActivity` | UNKNOWN |
| 3528 | activity | `com.intercom.input.gallery.GalleryInputFullScreenActivity` | UNKNOWN |
| 3532 | activity | `com.intercom.input.gallery.GalleryLightBoxActivity` | UNKNOWN |
| 3540 | activity | `com.bytedance.sdk.openadsdk.activity.TTLandingPageActivity` | UNKNOWN |
| 3545 | activity | `com.bytedance.sdk.openadsdk.activity.TTPlayableLandingPageActivity` | UNKNOWN |
| 3550 | activity | `com.bytedance.sdk.openadsdk.activity.TTVideoLandingPageLink2Activity` | UNKNOWN |
| 3555 | activity | `com.bytedance.sdk.openadsdk.activity.TTDelegateActivity` | UNKNOWN |
| 3559 | activity | `com.bytedance.sdk.openadsdk.activity.TTWebsiteActivity` | UNKNOWN |
| 3567 | activity | `com.bytedance.sdk.openadsdk.activity.TTAppOpenAdActivity` | UNKNOWN |
| 3572 | activity | `com.bytedance.sdk.openadsdk.activity.TTRewardVideoActivity` | UNKNOWN |
| 3577 | activity | `com.bytedance.sdk.openadsdk.activity.TTRewardExpressVideoActivity` | UNKNOWN |
| 3582 | activity | `com.bytedance.sdk.openadsdk.activity.TTFullScreenVideoActivity` | UNKNOWN |
| 3587 | activity | `com.bytedance.sdk.openadsdk.activity.TTFullScreenExpressVideoActivity` | UNKNOWN |
| 3592 | activity | `com.bytedance.sdk.openadsdk.activity.TTInterstitialActivity` | UNKNOWN |
| 3597 | activity | `com.bytedance.sdk.openadsdk.activity.TTInterstitialExpressActivity` | UNKNOWN |
| 3602 | activity | `com.bytedance.sdk.openadsdk.activity.TTAdActivity` | UNKNOWN |
| 3607 | activity | `com.mbridge.msdk.reward.player.MBRewardVideoActivity` | UNKNOWN |
| 3612 | activity | `com.mbridge.msdk.activity.MBCommonActivity` | UNKNOWN |
| 3618 | activity | `com.mbridge.msdk.out.LoadingActivity` | UNKNOWN |

## Appendix B. Selected resource evidence ledger

All entries below were read from the **default** string-resource configuration in R1. Resource presence is DECLARED; feature activation and runtime use remain UNKNOWN. Only short evidence excerpts are retained; longer copy, vector path data, application identifiers/secrets and full resource tables are intentionally absent. The clone should supply independent wording. Resource names/IDs remain usable when a long value is omitted.

| Resource ID | String evidence locator | Short literal excerpt (JSON escaped) |
|---|---|---|
| `0x7f110026` | `string/about_dialog_version` | "Version:" |
| `0x7f11002b` | `string/account_login_youtube` | "Sign in with YouTube" |
| `0x7f11002c` | `string/account_youtube_history` | "History and Watch Later" |
| `0x7f11002d` | `string/account_youtube_library_description` | "Sync your YouTube Library" |
| `0x7f11002f` | `string/account_youtube_restricted_mode_restart_tip` | "Restart app to turn on restricted mode" |
| `0x7f110030` | `string/account_youtube_subscribe_description` | "Sync all the channels you subscribed" |
| `0x7f110048` | `string/add_new_site` | "Add a new site" |
| `0x7f11004c` | `string/add_to_watch_later` | "Add to Watch later" |
| `0x7f11005a` | `string/allow_all_files_access_to_save` | "Allow all files access to save" |
| `0x7f110060` | `string/allow_files_access_to_use_vault` | "Allow files access to use vault" |
| `0x7f110061` | `string/allow_files_access_to_view_and_download_status` | "Allow files access to view download status" |
| `0x7f110063` | `string/allow_storage_permission` | "Allow storage access to show downloaded files" |
| `0x7f110070` | `string/app_manager_delete_hint` | "%d unused apps occupy %s" |
| `0x7f110073` | `string/app_search_no_input` | "Enter search terms" |
| `0x7f110074` | `string/app_theme` | "App theme" |
| `0x7f110079` | `string/apply_new_language` | "Restart Snaptube to apply the new language?" |
| `0x7f110083` | `string/auto_translate` | "Auto translate" |
| `0x7f110088` | `string/batch_download_count` | "Download (%d)" |
| `0x7f11008f` | `string/battery_freezing` | "Freezing Apps" |
| `0x7f110099` | `string/battery_optimized` | "Battery optimized!" |
| `0x7f11009c` | `string/battery_temperature` | "Battery temperature" |
| `0x7f11009e` | `string/battery_voltage` | "Battery voltage" |
| `0x7f1100a2` | `string/bookmark_my_website` | "My Websites" |
| `0x7f1100a3` | `string/boost_desc` | "Boost in one click" |
| `0x7f1100a6` | `string/browser_bookmarked` | "Bookmarked" |
| `0x7f1100a8` | `string/browser_tab_incognito` | "Incognito" |
| `0x7f1100a9` | `string/browser_tab_normal` | "Normal" |
| `0x7f1100b4` | `string/button_download_again` | "Download again" |
| `0x7f1100c2` | `string/caption_auto_generate` | "%s (Auto generated)" |
| `0x7f1100cc` | `string/change_password` | "Change password" |
| `0x7f1100da` | `string/checkbox_add_to_homepage` | "Add to speed dial as well" |
| `0x7f1100de` | `string/choose_music_info_provider` | "Choose another source or edit manually" |
| `0x7f1100df` | `string/choose_your_language` | "Choose your language" |
| `0x7f1100e0` | `string/clean_access_data_hint` | "To clean deeply above Android 11, please allow the data access" |
| `0x7f1100e2` | `string/clean_access_files_hint` | "To scan all files above Android 11, please allow all files access" |
| `0x7f1100eb` | `string/clean_end_no_junk` | "No junk files to clean. Perfect!" |
| `0x7f1100f1` | `string/clean_home_download_hint` | "Delete files to free up storage" |
| `0x7f1100f6` | `string/clean_junk_selected` | "Junk files selected: %s" |
| `0x7f1100f7` | `string/clean_loading` | "Cleaning" |
| `0x7f110104` | `string/clean_manager_sort_last` | "Sort by last used" |
| `0x7f110105` | `string/clean_manager_sort_name` | "Sort by name A-Z" |
| `0x7f110106` | `string/clean_manager_sort_size` | "Sort by size" |
| `0x7f110108` | `string/clean_manager_uninstall` | "Uninstall %s" |
| `0x7f110115` | `string/clean_scan_junk_title` | "Junk files" |
| `0x7f110116` | `string/clean_setting_cache_title` | "App Cache" |
| `0x7f110119` | `string/clean_setting_data_title` | "App Data" |
| `0x7f11011b` | `string/clean_setting_dialog_msg` | "Clearing App data will reset the app and your history data will be permanently deleted. Do you want to proceed?" |
| `0x7f110128` | `string/clean_usage_access_tittle` | "Usage access required" |
| `0x7f110133` | `string/click_gray_download_btn_prompt` | "This item can’t be accessed, please slide this page or try others" |
| `0x7f110139` | `string/close_all_tabs` | "Close normal tabs" |
| `0x7f11013a` | `string/close_batch_download` | "Sure to quit downloading the selected videos?" |
| `0x7f11013c` | `string/close_incognito_tabs` | "Close incognito tabs" |
| `0x7f110140` | `string/comment_replies_hint` | "Add a reply…" |
| `0x7f110142` | `string/comments` | "Comments" |
| `0x7f11015c` | `string/content_permission_dialog` | "Tapping Home and Back button while watching continues playback in a miniature player on top of other apps" |
| `0x7f110161` | `string/convert_media_file_warning` | "not enough space to convert" |
| `0x7f110162` | `string/converting` | "Converting" |
| `0x7f110163` | `string/converting_mp3_progress` | "Converting %d%%…" |
| `0x7f110166` | `string/copy_link_notification` | "Copy Link Notification" |
| `0x7f110167` | `string/copy_link_title` | "Download from the link you copied?" |
| `0x7f11016b` | `string/create_folder_content` | "Enter a name for the new folder" |
| `0x7f110170` | `string/creators_to_follow` | "Creators to Follow" |
| `0x7f110175` | `string/data_free_hint` | "Data-free! Offline transfer." |
| `0x7f110177` | `string/debug_not_allowed` | "Debug mode is not allowed, exit app" |
| `0x7f110181` | `string/delete_download_dialog_title` | "Delete Task" |
| `0x7f110182` | `string/delete_failed_try_again_later` | "Delete failed. Try again later." |
| `0x7f110184` | `string/delete_item_success` | "Delete successful." |
| `0x7f110185` | `string/delete_permanent_days_tip` | "Files will be permanently deleted after 30 days." |
| `0x7f110187` | `string/delete_record_subtitle` | "You can't recover these files after deletion" |
| `0x7f110188` | `string/delete_single_download_tasks_tips` | "Are you sure you want to delete this task?" |
| `0x7f11018b` | `string/detail_video_duration` | "Duration" |
| `0x7f11018c` | `string/detail_video_size` | "Size" |
| `0x7f11018d` | `string/detail_video_source` | "Source" |
| `0x7f11018e` | `string/detail_video_type` | "Format" |
| `0x7f110191` | `string/dialog_bt_plugin_download_tip` | "This is a torrent file. Please download BT plugin to download movies through torrent." |
| `0x7f110193` | `string/dialog_message_not_in_detail_page` | "Please choose a video you want to download. After that, Snaptube will automatically find the video resource for you to download!" |
| `0x7f110194` | `string/dialog_message_wait_for_video_tag` | [long text omitted; see exact APK resource] |
| `0x7f110198` | `string/dialog_plugin_fail_tip` | "Update download failed. Please try again." |
| `0x7f11019c` | `string/dialog_prompt_add_to_bookmark` | "You can add a website to bookmark" |
| `0x7f11019e` | `string/dialog_subscription_content` | "Are you sure you want to unsubscribe from %1$s?" |
| `0x7f1101a0` | `string/dialog_title_not_in_detail_page` | "No Video Resource Found" |
| `0x7f1101aa` | `string/download_apk_to_upgrade` | "Download APK to upgrade" |
| `0x7f1101ab` | `string/download_as` | "Download video as" |
| `0x7f1101ae` | `string/download_confirming_file_total_size` | "Confirming file size" |
| `0x7f1101af` | `string/download_continue_all` | "Continue all" |
| `0x7f1101b0` | `string/download_creating_file` | "Processing file %1$d%%" |
| `0x7f1101b5` | `string/download_folder_is_private_title` | "WARNING (READ THEM ALL)" |
| `0x7f1101bc` | `string/download_notification_resource_download_complete` | "Completed, click to play" |
| `0x7f1101bd` | `string/download_pause_all` | "Pause All" |
| `0x7f1101bf` | `string/download_playlist_title` | "Playlist download" |
| `0x7f1101c0` | `string/download_progress_notifcation` | "Download progress" |
| `0x7f1101ca` | `string/downloading_codec_plugin` | "Downloading codec plugin…" |
| `0x7f1101cc` | `string/drag_process_bar_guide` | "Double tap left or right to skip 10 seconds." |
| `0x7f1101cf` | `string/drawer_title_share` | "Share Snaptube" |
| `0x7f1101f1` | `string/error_msg_file_not_exists` | "The file does not exist." |
| `0x7f1101f2` | `string/error_msg_format_not_supported` | "The format is not supported." |
| `0x7f1101f3` | `string/error_no_video_activity` | "No App found supporting video preview" |
| `0x7f1101f5` | `string/error_over_count_default` | "You have reached max selectable" |
| `0x7f1101f7` | `string/error_over_original_size` | "Can't select the images larger than %1$d MB" |
| `0x7f1101f9` | `string/error_type_conflict` | "Can't select images and videos at the same time" |
| `0x7f11022b` | `string/exoplayer_error_load_show_message` | "Failed to load video." |
| `0x7f110237` | `string/fail_sending_email` | "Email app not found, contact %1$s" |
| `0x7f110239` | `string/failed_live_video` | "Failed (live video)" |
| `0x7f11023e` | `string/fast_transfer_hint` | "Fast transfer：10X faster" |
| `0x7f110243` | `string/feedback_details_hint` | "Tell us a bit more about your questions or suggestions." |
| `0x7f110247` | `string/feedback_too_frequent_notice` | "Your feedback was sent too frequently, please try again later" |
| `0x7f110271` | `string/forget_password` | "Forgot password" |
| `0x7f110288` | `string/give_up_feedback_ask` | "Discard feedback?" |
| `0x7f1102cf` | `string/installation_failed_try_again_later` | "Installation failed.Try again later." |
| `0x7f1102ea` | `string/key_setting_home_decoration` | "setting_home_decoration" |
| `0x7f1102eb` | `string/key_setting_home_decoration_divider` | "setting_home_decoration_divider" |
| `0x7f1102ec` | `string/key_setting_home_title` | "setting_home_title" |
| `0x7f1102ed` | `string/key_setting_system_setting_theme` | "setting_system_setting_theme" |
| `0x7f1102ee` | `string/key_setting_theme_dark` | "setting_theme_dark" |
| `0x7f1102ef` | `string/key_setting_theme_light` | "setting_theme_light" |
| `0x7f110314` | `string/live_download_fail_reason` | "Live video download is currently not supported." |
| `0x7f11034f` | `string/mbridge_cm_feedback_dialog_title` | "Report Ads" |
| `0x7f110360` | `string/media_or_file_error` | "Fail to save file to SD card. Remove SD card and put it back in to try again." |
| `0x7f11037f` | `string/more_formats` | "More formats" |
| `0x7f110383` | `string/mp3_160k_discription` | "MP3 (160K), support Bluetooth speaker, mobile phone, car, watch etc." |
| `0x7f1103aa` | `string/music_album` | "Album" |
| `0x7f1103ab` | `string/music_artist` | "Artist" |
| `0x7f1103ac` | `string/music_artwork` | "Cover" |
| `0x7f1103af` | `string/music_classic_320k_label` | "Slow" |
| `0x7f1103b0` | `string/music_classic_option` | "Classic MP3" |
| `0x7f1103b2` | `string/music_fast_128k_description` | "M4A, best choice for mobile phone" |
| `0x7f1103b4` | `string/music_fast_discription` | "M4A (128K), best for mobile play" |
| `0x7f1103b7` | `string/music_play_all` | "Play All" |
| `0x7f1103b8` | `string/music_play_failed_toast` | "Failed to play" |
| `0x7f1103b9` | `string/music_play_toast` | "The music is playing." |
| `0x7f1103bb` | `string/music_title` | "Title" |
| `0x7f1103bd` | `string/myfiles_delete_confirm` | "Are you sure you want to delete files from phone?" |
| `0x7f1103be` | `string/myfiles_downloaded` | "Downloaded" |
| `0x7f1103bf` | `string/myfiles_search` | "Search local files" |
| `0x7f1103c1` | `string/myfiles_search_no_result` | "No result found, search for %s online" |
| `0x7f1103c2` | `string/myfiles_wacleaner_hint1` | "WhatsApp files take up %s storage" |
| `0x7f1103c6` | `string/net_error_tap_to_retry` | "Please check your network connection and tap to retry" |
| `0x7f1103c9` | `string/network_error` | "Network error" |
| `0x7f1103ce` | `string/new_incognito_tab` | "New incognito tab" |
| `0x7f1103d6` | `string/no_browser` | "No browser installed on your phone." |
| `0x7f1103d7` | `string/no_captions_prompt` | "No captions available for this video." |
| `0x7f1103fe` | `string/notification_title_download_fail` | "Download failed, click to retry" |
| `0x7f110400` | `string/notification_title_download_success` | "Download completed, click to check" |
| `0x7f110411` | `string/open_resource_failed` | "%1$s failed to open" |
| `0x7f110416` | `string/other_error_tap_to_retry` | "Sorry, something went wrong. Tap to retry." |
| `0x7f11041b` | `string/p4_search_clean_history_dialog_message` | "Are you sure you want to clear your search history?" |
| `0x7f11041d` | `string/p4_search_clean_history_toast` | "search history cleared" |
| `0x7f110426` | `string/path_error_alert_message` | "The download path you’ve chosen is missing, possibly due to SD card being removed or damaged" |
| `0x7f110444` | `string/play_as_audio` | "Play as audio" |
| `0x7f110446` | `string/play_live_video_toast` | "Live streaming is not supported" |
| `0x7f110447` | `string/play_mode_all_loop` | "Loop Playlist" |
| `0x7f110448` | `string/play_mode_random` | "Shuffle All" |
| `0x7f110449` | `string/play_mode_single_loop` | "Single loop" |
| `0x7f11044b` | `string/play_queue_full_toast` | "Reached the limit of the playlist" |
| `0x7f11044c` | `string/play_queue_title` | "Play queue" |
| `0x7f11044e` | `string/play_with_snaptube` | "Play with Snaptube" |
| `0x7f110467` | `string/please_enter_a_valid_download_link` | "Please enter a valid download link" |
| `0x7f110471` | `string/preparing_to_download` | "Preparing to download..." |
| `0x7f110473` | `string/privacy_policy` | "Privacy Policy" |
| `0x7f110486` | `string/read_music_meta_failed` | "Failed to read file info" |
| `0x7f11048c` | `string/recover` | "Recover" |
| `0x7f11048d` | `string/recover_deleted_files_title` | "Recover deleted files" |
| `0x7f11048e` | `string/recover_failed_try_again_later` | "Recover failed. Try again later." |
| `0x7f11048f` | `string/recover_files_download_task_start` | "Download started" |
| `0x7f110491` | `string/recovering` | "Recovering..." |
| `0x7f110492` | `string/recycle_bin` | "Recycle bin" |
| `0x7f11049a` | `string/remove_from_watch_history` | "Remove from Watch History" |
| `0x7f1104a9` | `string/resolution_fail` | "Can’t switch resolutions for this video." |
| `0x7f1104aa` | `string/resolve_failed` | "Resolve url failed" |
| `0x7f1104b1` | `string/save_music_info_failed` | "Failed to save file info" |
| `0x7f1104c4` | `string/search_no_results_subtitle` | "Try different keywords or remove search filters" |
| `0x7f1104c5` | `string/search_no_results_title` | "No results found" |
| `0x7f1104c8` | `string/searching` | "Searching" |
| `0x7f1104c9` | `string/security_email` | "Security email" |
| `0x7f1104d1` | `string/select_folder_content` | "Do you want to use this folder as your download path?" |
| `0x7f1104d3` | `string/select_format_toast` | "Please select a format" |
| `0x7f1104db` | `string/send_feedback_ask` | "Send feedback？" |
| `0x7f11053d` | `string/setting_dialog_already_new_version` | "This is the newest version" |
| `0x7f11053e` | `string/setting_dialog_checking_update` | "Checking for update…" |
| `0x7f110544` | `string/setting_floating_window_desc` | "Enable to play videos in floating window" |
| `0x7f110547` | `string/setting_music_lockscreen_desc` | "Enable to play music on locked screen" |
| `0x7f11054b` | `string/setting_system_setting_theme` | "Use system setting" |
| `0x7f11054c` | `string/setting_toast_update_failed` | "Operation failed, please try again" |
| `0x7f110553` | `string/settings_restricted_mode_desc` | "This helps hide potentially mature content. No filter is 100% accurate" |
| `0x7f110578` | `string/sign_in_expired_tip` | "Your sign-in has expired, please sign in again to continue." |
| `0x7f110579` | `string/sign_in_required_tip` | "Sign-in is required, please sign in to continue." |
| `0x7f110582` | `string/sort_by_date_oldest` | "Sort by oldest added" |
| `0x7f110583` | `string/sort_by_date_recently` | "Sort by newest added" |
| `0x7f110584` | `string/sort_by_length_largest` | "Sort by largest file" |
| `0x7f110585` | `string/sort_by_length_smallest` | "Sort by smallest file" |
| `0x7f11059f` | `string/status_canceled` | "Canceled" |
| `0x7f1105a0` | `string/status_downloading` | "Downloading…" |
| `0x7f1105a1` | `string/status_failed` | "Failed, click to retry" |
| `0x7f1105a2` | `string/status_failed_no_enough_space` | "Failed, not enough storage space" |
| `0x7f1105a3` | `string/status_offline_wifi_excuting` | "Waiting for network" |
| `0x7f1105a4` | `string/status_paused` | "Paused" |
| `0x7f1105a5` | `string/status_pending` | "Waiting…" |
| `0x7f1105a6` | `string/status_pending_for_wifi` | "Waiting for Wi-Fi" |
| `0x7f1105a7` | `string/status_success` | "Download completed" |
| `0x7f1105a8` | `string/status_waiting_for_sdcard` | "SD card removed" |
| `0x7f1105bf` | `string/tab_sites` | "VIDEO SITES" |
| `0x7f1105c0` | `string/tab_title_all_musics` | "Music" |
| `0x7f1105c1` | `string/tab_title_all_videos` | "Video" |
| `0x7f1105c9` | `string/terms_of_service_non_translate` | "Terms of Service" |
| `0x7f1105ec` | `string/tip_reply_error_by_channel` | "Cannot reply because channel is not created" |
| `0x7f1105ed` | `string/tip_reply_error_by_login` | "You have logged out" |
| `0x7f1105fe` | `string/toast_addfolder_failed` | "Failed to create folder" |
| `0x7f110608` | `string/toast_not_input_foldername` | "Please input folder name" |
| `0x7f11061a` | `string/transfer` | "Transfer" |
| `0x7f11061e` | `string/trash_download_all_failed` | "Failed to add download tasks." |
| `0x7f11061f` | `string/trash_download_some_failed` | "%1$s tasks added.%2$s tasks add failed." |
| `0x7f1106c3` | `string/unsent_feedback_remind` | "You have unsent feedback. Are you sure you want to leave?" |
| `0x7f1106d9` | `string/vault_all_locks_failed` | "Lock failed" |
| `0x7f1106dc` | `string/vault_dialog_outside_locking` | "Locking into Snaptube Vault" |
| `0x7f1106e3` | `string/vault_email_verify_guide_verify` | "Log in to your security email account to verify and reset your password" |
| `0x7f1106e4` | `string/vault_empty_tips` | "Files in Vault won't be seen in Play tab" |
| `0x7f1106e5` | `string/vault_forget_verify_guide` | "Verify your security email to reset your password." |
| `0x7f1106e6` | `string/vault_format_switch_on_toast` | "Lock mode is ON. This file will be downloaded privately and locked into Vault." |
| `0x7f1106e8` | `string/vault_lock_failed_no_access` | "No access to lock system files" |
| `0x7f1106e9` | `string/vault_lock_failed_no_space` | "Not enough space, please free up your phone storage" |
| `0x7f1106ea` | `string/vault_lock_failed_not_exist` | "This original file does not exist" |
| `0x7f1106ec` | `string/vault_locked_successfully` | "Locked successfully!" |
| `0x7f1106f0` | `string/vault_password_dialog_set` | "Set password" |
| `0x7f1106f2` | `string/vault_photo` | "Photo" |
| `0x7f1106f4` | `string/vault_search` | "Search private files" |
| `0x7f1106f6` | `string/vault_setting_password_tittle` | "Vault password" |
| `0x7f1106f7` | `string/vault_unlock_batch_failed` | "%s files unlocked successfully. %s files failed to unlock." |
| `0x7f1106f8` | `string/vault_unlock_to_back_up_folder_check` | "The original path is unavailable. Do you want to unlock the file(s) to the back up folder?" |
| `0x7f110702` | `string/video_1080p_description` | "High details for full screen play" |
| `0x7f110703` | `string/video_144p_description` | "Poor video quality" |
| `0x7f110705` | `string/video_240p_description` | "Low quality for quick play" |
| `0x7f110706` | `string/video_2K_description` | "High details for big screen play" |
| `0x7f110707` | `string/video_360p_description` | "Normal quality for quick play" |
| `0x7f110708` | `string/video_480p_description` | "Normal quality for quick play" |
| `0x7f110709` | `string/video_4K_description` | "High details for big screen play" |
| `0x7f11070a` | `string/video_720p_description` | "Clear view and quick play" |
| `0x7f11070d` | `string/video_description_loading` | "Loading..." |
| `0x7f110712` | `string/video_filter_duration_long_name` | "20+ minutes" |
| `0x7f110714` | `string/video_filter_duration_medium_name` | "4-20 minutes" |
| `0x7f110716` | `string/video_filter_duration_short_name` | "0-4 minutes" |
| `0x7f110718` | `string/video_filter_uploadtime_month_name` | "This Month" |
| `0x7f110719` | `string/video_filter_uploadtime_today_name` | "Today" |
| `0x7f11071a` | `string/video_filter_uploadtime_week_name` | "This Week" |
| `0x7f11071f` | `string/video_play_speed_fast_double` | "2.0X" |
| `0x7f110720` | `string/video_play_speed_fast_half` | "1.5X" |
| `0x7f110721` | `string/video_play_speed_fast_quarter` | "1.25X" |
| `0x7f110722` | `string/video_play_speed_normal` | "1.0X" |
| `0x7f110724` | `string/video_play_speed_slow_half` | "0.5X" |
| `0x7f110725` | `string/video_play_speed_slow_three_quarters` | "0.75X" |
| `0x7f110726` | `string/video_player_fill_parent` | "Auto fit" |
| `0x7f110729` | `string/video_player_wrap_content` | "Original" |
| `0x7f11072f` | `string/view_status_in_whatsapp_to_update` | "View status in %s to update" |
| `0x7f110733` | `string/vip_fail_launch_google_play` | "Failed to launch Google Play" |
| `0x7f110734` | `string/vip_licence_message` | [long text omitted; see exact APK resource] |
| `0x7f110735` | `string/vip_note` | "Note: we cannot block the embedded ads from public websites." |
| `0x7f11075a` | `string/watch_ad_to_download` | "Watch ad to download" |
| `0x7f11075b` | `string/watch_full_status_you_want_to_download` | "Watch full status you want to download" |
| `0x7f110765` | `string/whatsapp_status_saver` | "WhatsApp status saver" |
| `0x7f11076b` | `string/your_feedback_have_new_reply` | "Your feedback has new reply" |
| `0x7f110777` | `string/youtube_sign_in` | "Sign in" |
| `0x7f11077a` | `string/youtube_sign_out` | "Sign out" |
| `0x7f11077d` | `string/yt_extract_fail_sign_in` | "This video may be private or inappropriate. Sign in to YouTube to continue downloading." |

## Appendix C. Bundled site navigation inventory

Every entry is **DECLARED metadata only** from A1. These are historical strings in the selected APK, not recommendations, live links, observed requests, supported-download claims, or confirmation that a site still exists. Duplicates are preserved. No URLs were fetched. Icon payloads/URLs were not copied for implementation.

| A1 ordinal | Site label | Declared navigation URL | Working integration |
|---|---|---|---|
| 0 | YouTube | `https://m.youtube.com` | UNKNOWN |
| 1 | Vimeo | `https://vimeo.com/` | UNKNOWN |
| 2 | FunnyMP4 | `http://bit.ly/22uQgg6` | UNKNOWN |
| 3 | Instagram | `https://www.instagram.com/` | UNKNOWN |
| 4 | Wapking | `http://wapking.com` | UNKNOWN |
| 5 | Metacafe | `http://www.metacafe.com/` | UNKNOWN |
| 6 | Pagal Worlds | `http://bit.ly/2gGiWn6` | UNKNOWN |
| 7 | Freshmaza | `http://freshmaza.info` | UNKNOWN |
| 8 | Yum Video | `http://yumvideo.com` | UNKNOWN |
| 9 | Vuclip | `http://m.vuclip.com` | UNKNOWN |
| 10 | DailyTube | `http://dailytube.in` | UNKNOWN |
| 11 | LiveLeak | `http://liveleak.com` | UNKNOWN |
| 12 | Funny or Die | `http://funnyordie.com` | UNKNOWN |
| 13 | Youku | `http://www.youku.com` | UNKNOWN |
| 14 | VEVO | `http://www.vevo.com` | UNKNOWN |
| 15 | Metatube | `http://www.metatube.com` | UNKNOWN |
| 16 | Vine | `http://vine.com` | UNKNOWN |
| 17 | Dailymotion | `http://www.dailymotion.com/` | UNKNOWN |
| 18 | iQiyi | `http://www.iqiyi.com/` | UNKNOWN |
| 19 | Tudou | `http://www.tudou.com/` | UNKNOWN |
| 20 | Sapo | `http://videos.sapo.pt/` | UNKNOWN |
| 21 | Hotsouth | `http://hotsouth.net/` | UNKNOWN |
| 22 | Mirchifun | `http://mirchifun.com/` | UNKNOWN |
| 23 | ICC Cricket | `http://www.icc-cricket.com/` | UNKNOWN |
| 24 | Vid.me | `http://vid.me` | UNKNOWN |
| 25 | facebook | `https://m.facebook.com/` | UNKNOWN |
| 26 | ANIME FLV | `http://animeflv.net/` | UNKNOWN |
| 27 | Twitter | `http://mobile.twitter.com` | UNKNOWN |
| 28 | Odnoklassniki | `http://ok.ru/` | UNKNOWN |
| 29 | Mp4Mania | `http://mp4mania.com/` | UNKNOWN |
| 30 | Anghami | `https://play.anghami.com/explore` | UNKNOWN |
| 31 | Elanimeonline | `http://m.elanimeonline.com/` | UNKNOWN |
| 32 | Animalog | `http://animalog.com.br/` | UNKNOWN |
| 33 | AnimeQ | `http://www.animeq.com.br/` | UNKNOWN |
| 34 | Mthai | `http://video.mthai.com/` | UNKNOWN |
| 35 | Fresh Videoz | `https://goo.gl/Tc7cBM` | UNKNOWN |
| 36 | AnimeYT | `http://www.animeyt.tv/` | UNKNOWN |
| 37 | Bola | `http://www.bola.com/` | UNKNOWN |
| 38 | OK | `https://ok.ru/` | UNKNOWN |
| 39 | atozmp3 | `http://www.atozmp3.co/` | UNKNOWN |
| 40 | Djpunjab | `http://djpunjab.com` | UNKNOWN |
| 41 | tubetamil | `http://www.tubetamil.com/` | UNKNOWN |
| 42 | filmywap | `http://www.filmywap.com` | UNKNOWN |
| 43 | videoming | `http://videoming.com` | UNKNOWN |
| 44 | Kupee | `https://kupee.page.link/NLtk` | UNKNOWN |
| 45 | Kill Virus | `https://virusraid.page.link/zXbp` | UNKNOWN |
| 46 | Descuento | `https://csasail.com/collections/beauty` | UNKNOWN |
| 47 | Twitter | `http://mobile.twitter.com` | UNKNOWN |

## Completion boundary

This report covers the inspected package's declared feature families, preference keys/defaults, candidate state boundaries, manifest screen inventory, packaging/interface/network declarations and named error cases. **Every-user-visible-feature coverage, actual screens, observed state machines, exact file formats, captured protocols and persistence layout remain unconfirmed.** They cannot be recovered from these declarations alone. No section should be read as a successful black-box test or a verified complete clean-room clone contract.
