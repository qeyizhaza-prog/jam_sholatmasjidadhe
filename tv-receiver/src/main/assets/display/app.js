/**
 * Masjid Digital — Offline Smart Prayer Display Controller
 * Runs inside Android TV WebView (via window.MasjidBridge) or standalone browser preview.
 */
(function () {
  "use strict";

  const DAYS_ID = ["Minggu", "Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu"];
  const MONTHS_SHORT_ID = ["Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des"];
  const HIJRI_MONTHS_ID = [
    "Muharram", "Safar", "Rabiul Awal", "Rabiul Akhir",
    "Jumadil Awal", "Jumadil Akhir", "Rajab", "Syaban",
    "Ramadhan", "Syawal", "Dzulkaidah", "Dzulhijjah"
  ];

  // Compulsory prayers for next-prayer countdown (Syuruq/Terbit is sunrise info only per PRD 9.2)
  const COUNTDOWN_TARGETS = [
    { key: "subuh", label: "Subuh" },
    { key: "dzuhur", label: "Dzuhur" },
    { key: "ashar", label: "Ashar" },
    { key: "maghrib", label: "Maghrib" },
    { key: "isya", label: "Isya" }
  ];

  // Authentic Fadhilah (virtues) of each prayer time with Kitab Hadith references
  const FADHILAH_DATA = {
    subuh: {
      title: "FADHILAH SHOLAT SUBUH",
      body: "“Barangsiapa yang sholat Subuh berjamaah, maka ia berada dalam jaminan (perlindungan) Allah Subhanahu wa Ta'ala.”",
      ref: "Referensi: HR. Muslim No. 657 (Kitab Shahih Muslim — Bab Al-Masajid)"
    },
    dzuhur: {
      title: "FADHILAH SHOLAT DZUHUR",
      body: "“Sesungguhnya pintu-pintu langit dibuka saat matahari tergelincir (waktu Dzuhur) hingga sholat Dzuhur selesai; aku senang amalan shalihku diangkat pada waktu tersebut.”",
      ref: "Referensi: HR. Ahmad No. 23585 & At-Tirmidzi No. 478 (Kitab Sunan At-Tirmidzi)"
    },
    jumuah: {
      title: "FADHILAH WAKTU JUM'AT",
      body: "“Barangsiapa mandi pada hari Jumat, bersegera menuju masjid, mendengarkan khutbah dengan seksama dan diam, maka diampuni dosa-dosanya antara Jumat itu dengan Jumat berikutnya ditambah tiga hari.”",
      ref: "Referensi: HR. Muslim No. 857 (Kitab Shahih Muslim — Bab Al-Jumu'ah)"
    },
    ashar: {
      title: "FADHILAH SHOLAT ASHAR",
      body: "“Barangsiapa yang mengerjakan sholat Bardain (Subuh dan Ashar) secara terjaga, maka ia akan masuk surga.”",
      ref: "Referensi: HR. Bukhari No. 574 & Muslim No. 635 (Shahih Al-Bukhari & Shahih Muslim)"
    },
    maghrib: {
      title: "FADHILAH SHOLAT MAGHRIB",
      body: "“Umatku akan senantiasa berada di atas fitrah (kebaikan) selama mereka tidak mengakhirkan sholat Maghrib hingga bintang-bintang bertaburan di langit.”",
      ref: "Referensi: HR. Abu Dawud No. 418 & Ahmad No. 17120 (Kitab Sunan Abi Dawud)"
    },
    isya: {
      title: "FADHILAH SHOLAT ISYA",
      body: "“Barangsiapa sholat Isya berjamaah maka seakan-akan ia sholat separuh malam; dan barangsiapa sholat Subuh berjamaah maka seakan-akan ia sholat sepanjang malam.”",
      ref: "Referensi: HR. Muslim No. 656 (Kitab Shahih Muslim — Bab Al-Masajid)"
    }
  };

  const DEFAULT_STATE = {
    settings: {
      mosqueName: "MASJID AL-JABBAR",
      mosqueAddress: "Prima Agung Sedayu - Yogyakarta",
      timezone: "Asia/Jakarta",
      gregorianOffsetDays: 0,
      hijriOffsetDays: 0,
      clockCorrectionMinutes: 0,
      showSeconds: false,
      muadzinMode: true,
      audioMuted: true,
      defaultSlideDurationSec: 10,
      posterIntervalMinutes: 0,
      slideTransitionStyle: "FADE",
      tickerSpeedPxPerSec: 65,
      iqomahEnabled: true,
      iqomahMinutes: 10,
      prayerBreakEnabled: true,
      prayerBreakMinutes: 15,
      powerSaveEnabled: true,
      powerSaveStartTime: "22:00",
      powerSaveDurationHours: 5,
      jumatModeEnabled: true,
      jumatKhutbahMinutes: 35,
      jumatKhatibName: "",
      fadhilahEnabled: true,
      fadhilahLeadMinutes: 15,
      tarhimEnabled: true,
      tarhimLeadMinutes: 18,
      cameraDisplayEnabled: false,
      cameraDisplayMode: "FULL_SCREEN",
      displayTheme: "AL_JABBAR",
      colorPalette: "DEFAULT"
    },
    todaySchedule: {
      date: formatDateYmd(new Date()),
      imsak: "03:47",
      subuh: "03:57",
      syuruq: "05:17",
      dzuhur: "11:42",
      ashar: "15:08",
      maghrib: "17:59",
      isya: "19:15"
    },
    tomorrowSchedule: {
      date: formatDateYmd(new Date(Date.now() + 86400000)),
      imsak: "03:48",
      subuh: "03:58",
      syuruq: "05:18",
      dzuhur: "11:42",
      ashar: "15:08",
      maghrib: "17:59",
      isya: "19:15"
    },
    announcements: [
      {
        id: "default-1",
        title: "QS. At-Taubah: 17",
        body: "Tidaklah pantas orang-orang musyrik itu memakmurkan mesjid-mesjid Allah, sedang mereka mengakui bahwa mereka sendiri kafir.",
        isActive: true,
        displayMode: "TICKER"
      },
      {
        id: "default-2",
        title: "Adab Masjid",
        body: "Mohon luruskan dan rapatkan shaf serta nonaktifkan dering ponsel selama berada di dalam masjid.",
        isActive: true,
        displayMode: "TICKER"
      }
    ],
    playlistMedia: [
      {
        id: "def_makkah_night",
        url: "defaults/default_slide_2_makkah_night.jpg",
        mediaType: "IMAGE",
        durationSec: 10,
        title: "Masjidil Haram Makkah",
        displayFitMode: "FULL_SCREEN"
      },
      {
        id: "def_kabah_door",
        url: "defaults/default_slide_3_kabah_door.webp",
        mediaType: "IMAGE",
        durationSec: 10,
        title: "Pintu Emas Ka'bah",
        displayFitMode: "FULL_SCREEN"
      },
      {
        id: "def_nabawi_raudhah",
        url: "defaults/default_slide_1_nabawi.jpg",
        mediaType: "IMAGE",
        durationSec: 10,
        title: "Raudhah Masjid Nabawi",
        displayFitMode: "CENTER_SCREEN"
      },
      {
        id: "def_makkah_madinah_vid",
        url: "defaults/default_slide_4_makkah_madinah.mp4",
        mediaType: "VIDEO",
        durationSec: 30,
        title: "Cinematic Makkah & Madinah",
        displayFitMode: "FULL_SCREEN"
      }
    ],
    syncStatusText: null
  };

  let state = DEFAULT_STATE;
  let playlistIndex = 0;
  let playlistTimer = null;
  let posterIntervalTimer = null;
  let singlePassRemaining = 0;
  let activeImageLayer = "a";
  let cardAnnouncementIndex = 0;
  let cardAnnouncementTimer = null;
  let testAnnouncementTimer = null;

  // DOM References
  const elApp = document.getElementById("app");
  const elClockTime = document.getElementById("clock-time");
  const elClockSeconds = document.getElementById("clock-seconds");
  const elMosqueName = document.getElementById("mosque-name");
  const elMosqueAddress = document.getElementById("mosque-address");
  const elRoyalMosqueName = document.getElementById("royal-mosque-name");
  const elRoyalMosqueAddress = document.getElementById("royal-mosque-address");
  const elRoyalCombinedDate = document.getElementById("royal-combined-date");
  const elRoyalCountdownPill = document.getElementById("royal-countdown-pill");
  const elRoyalCountdownLabel = document.getElementById("royal-countdown-label");
  const elRoyalCountdownTimer = document.getElementById("royal-countdown-timer");
  const elLabelDzuhur = document.getElementById("label-dzuhur");
  const elHandHour = document.getElementById("hand-hour");
  const elHandMinute = document.getElementById("hand-minute");
  const elHandSecond = document.getElementById("hand-second");
  const elHeaderLogoImg = document.getElementById("header-logo-img");
  const elRoyalDefaultEmblem = document.getElementById("royal-default-emblem");
  const elRoyalLogoImg = document.getElementById("royal-logo-img");
  const elPowerSaveOverlay = document.getElementById("powersave-overlay");
  const elPowerSaveClock = document.getElementById("powersave-clock");
  const elPowerSaveMosque = document.getElementById("powersave-mosque");
  const elPowerSaveStatus = document.getElementById("powersave-status");
  const elGregorianDate = document.getElementById("gregorian-date");
  const elHijriDate = document.getElementById("hijri-date");
  const elBtnMute = document.getElementById("btn-mute");
  const elIconMuted = document.getElementById("icon-muted");
  const elIconUnmuted = document.getElementById("icon-unmuted");
  const elMuadzinPill = document.getElementById("muadzin-pill");
  const elTarhimPill = document.getElementById("tarhim-pill");
  const elTarhimPillText = document.getElementById("tarhim-pill-text");
  const elSyncPill = document.getElementById("sync-status-pill");
  const elSyncText = document.getElementById("sync-status-text");
  const elCountdownLabel = document.getElementById("countdown-label");
  const elCountdownTimer = document.getElementById("countdown-timer");
  const elTickerTrack = document.getElementById("ticker-track");
  const elTickerContent = document.getElementById("ticker-content");
  const elMediaBlurBg = document.getElementById("media-blur-bg");
  const elMediaImgA = document.getElementById("media-img-a");
  const elMediaImgB = document.getElementById("media-img-b");
  const elMediaVideo = document.getElementById("media-video");
  const elSlideIndicators = document.getElementById("slide-indicators");
  const elAnnCard = document.getElementById("announcement-card");
  const elAnnCardTitle = document.getElementById("announcement-card-title");
  const elAnnCardBody = document.getElementById("announcement-card-body");
  const elIqomahOverlay = document.getElementById("iqomah-overlay");
  const elIqomahTitle = document.getElementById("iqomah-prayer-title");
  const elIqomahTimer = document.getElementById("iqomah-timer");
  const elIqomahProgress = document.getElementById("iqomah-progress");
  const elBreakOverlay = document.getElementById("break-overlay");
  const elBreakTitle = document.getElementById("break-prayer-title");
  const elBreakTimer = document.getElementById("break-timer");
  const elBreakProgress = document.getElementById("break-progress");
  const elJumatOverlay = document.getElementById("jumat-overlay");
  const elJumatKhatibTitle = document.getElementById("jumat-khatib-title");
  const elJumatTimer = document.getElementById("jumat-timer");
  const elJumatProgress = document.getElementById("jumat-progress");
  const elPreAdzanOverlay = document.getElementById("preadzan-overlay");
  const elPreAdzanTitle = document.getElementById("preadzan-prayer-title");
  const elPreAdzanTimer = document.getElementById("preadzan-timer");
  const elPreAdzanProgress = document.getElementById("preadzan-progress");
  const elFadhilahCard = document.getElementById("fadhilah-card");
  const elFadhilahBadge = document.getElementById("fadhilah-badge");
  const elFadhilahBody = document.getElementById("fadhilah-body");
  const elFadhilahRef = document.getElementById("fadhilah-ref");
  const elIqomahFadhilahBox = document.getElementById("iqomah-fadhilah-box");
  const elIqomahFadhilahTitle = document.getElementById("iqomah-fadhilah-title");
  const elIqomahFadhilahBody = document.getElementById("iqomah-fadhilah-body");
  const elIqomahFadhilahRef = document.getElementById("iqomah-fadhilah-ref");

  // Optional simulation state triggered from TV Admin Panel
  let simulatedPhase = null; // { mode: "IQOMAH"|"BREAK", label: string, endsAtMs: number, totalSec: number }
  let powerSaveSimEndsAtMs = 0;
  let fadhilahTestTimer = null;
  let fadhilahTestActive = false;
  let isCurrentlyPowerSaving = false;

  // Beep & Tarhim audio state & deduplication keys
  let webAudioCtx = null;
  let lastAdzanBeepKey = "";
  let lastIqomahBeepKey = "";
  let tarhimWebAudio = null;
  let isTarhimPlaying = false;
  let lastTarhimPrayerKey = "";

  function setTarhimBadgeUi(active, label) {
    if (!elTarhimPill) return;
    if (active) {
      if (elTarhimPillText) elTarhimPillText.textContent = label || "Tarhim Menjelang Adzan";
      elTarhimPill.classList.remove("hidden");
    } else {
      elTarhimPill.classList.add("hidden");
    }
  }

  function startTarhim(label) {
    if (isCurrentlyPowerSaving) return;
    isTarhimPlaying = true;
    setTarhimBadgeUi(true, label);
    if (window.MasjidBridge && typeof window.MasjidBridge.startTarhim === "function") {
      try {
        window.MasjidBridge.startTarhim();
        return;
      } catch (_e) {}
    }
    // Browser preview fallback
    try {
      if (tarhimWebAudio) {
        tarhimWebAudio.pause();
        tarhimWebAudio = null;
      }
      tarhimWebAudio = new Audio("sounds/tarhim_audio.mp3");
      tarhimWebAudio.volume = 1.0;
      tarhimWebAudio.onended = function () {
        isTarhimPlaying = false;
        setTarhimBadgeUi(false, "");
      };
      const p = tarhimWebAudio.play();
      if (p && typeof p.catch === "function") p.catch(function () {});
    } catch (_e) {}
  }

  function stopTarhim() {
    isTarhimPlaying = false;
    setTarhimBadgeUi(false, "");
    if (window.MasjidBridge && typeof window.MasjidBridge.stopTarhim === "function") {
      try {
        window.MasjidBridge.stopTarhim();
      } catch (_e) {}
    }
    if (tarhimWebAudio) {
      try {
        tarhimWebAudio.pause();
        tarhimWebAudio.currentTime = 0;
      } catch (_e) {}
      tarhimWebAudio = null;
    }
  }

  window.setTarhimBadge = function (active, label) {
    isTarhimPlaying = !!active;
    setTarhimBadgeUi(!!active, label);
  };

  window.onTarhimPlaybackEnded = function () {
    isTarhimPlaying = false;
    setTarhimBadgeUi(false, "");
  };

  function playBeep(isFinal) {
    // Silent during Power-Save Sleep Mode!
    if (isCurrentlyPowerSaving) return;
    // 1. Prefer native Android TV SoundPool/MediaPlayer WAV playback (works over HDMI & never blocked by autoplay)
    if (window.MasjidBridge && typeof window.MasjidBridge.playCountdownBeep === "function") {
      try {
        window.MasjidBridge.playCountdownBeep(!!isFinal);
        return;
      } catch (_e) {}
    }

    // 2. Bundled WAV file playback (browser preview)
    try {
      const audio = new Audio(isFinal ? "sounds/beep_final.wav" : "sounds/beep_short.wav");
      audio.volume = 1.0;
      const p = audio.play();
      if (p && typeof p.catch === "function") {
        p.catch(function () { playWebAudioFallback(isFinal); });
      }
      return;
    } catch (_e) {}

    playWebAudioFallback(isFinal);
  }

  function playWebAudioFallback(isFinal) {
    // 3. Fallback Web Audio API oscillator
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      if (!webAudioCtx) webAudioCtx = new AudioCtx();
      if (webAudioCtx.state === "suspended") webAudioCtx.resume();

      const now = webAudioCtx.currentTime;
      const osc = webAudioCtx.createOscillator();
      const gain = webAudioCtx.createGain();
      osc.type = "sine";
      osc.frequency.setValueAtTime(isFinal ? 1175 : 880, now);

      const dur = isFinal ? 0.50 : 0.16;
      gain.gain.setValueAtTime(0.001, now);
      gain.gain.exponentialRampToValueAtTime(0.28, now + 0.015);
      gain.gain.exponentialRampToValueAtTime(0.001, now + dur);

      osc.connect(gain);
      gain.connect(webAudioCtx.destination);
      osc.start(now);
      osc.stop(now + dur + 0.02);
    } catch (_e) {}
  }

  function pad2(n) {
    return n < 10 ? "0" + n : String(n);
  }

  function formatDateYmd(d) {
    return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate());
  }

  function gregorianToHijri(gYear, gMonth, gDay) {
    let m = gMonth;
    let y = gYear;
    if (m < 3) {
      y -= 1;
      m += 12;
    }
    const a = Math.floor(y / 100);
    const b = 2 - a + Math.floor(a / 4);
    const jd = Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + gDay + b - 1524.5;

    const l = Math.floor(jd - 1948439.5) + 10632;
    const n = Math.floor((l - 1) / 10631);
    const l2 = l - 10631 * n + 354;
    const j = Math.floor((10985 - l2) / 5316) * Math.floor((50 * l2) / 17719) +
      Math.floor(l2 / 5670) * Math.floor((43 * l2) / 15238);
    const l3 = l2 - Math.floor((30 - j) / 15) * Math.floor((17719 * j) / 50) -
      Math.floor(j / 16) * Math.floor((15238 * j) / 43) + 29;

    const hMonth = Math.max(1, Math.min(12, Math.floor((24 * l3) / 709)));
    const hDay = Math.max(1, Math.min(30, l3 - Math.floor((709 * hMonth) / 24)));
    const hYear = 30 * n + j - 30;
    return { day: hDay, month: hMonth, year: hYear };
  }

  function formatHijri(date, offsetDays) {
    const adjusted = new Date(date.getTime() + (offsetDays || 0) * 86400000);
    const h = gregorianToHijri(adjusted.getFullYear(), adjusted.getMonth() + 1, adjusted.getDate());
    return pad2(h.day) + " " + (HIJRI_MONTHS_ID[h.month - 1] || "Muharram") + " " + h.year;
  }

  function parseHhmmToSeconds(hhmm) {
    if (!hhmm || typeof hhmm !== "string" || !hhmm.includes(":")) return null;
    const parts = hhmm.split(":");
    const h = parseInt(parts[0], 10);
    const m = parseInt(parts[1], 10);
    if (isNaN(h) || isNaN(m)) return null;
    return h * 3600 + m * 60;
  }

  function getNowAdjusted() {
    const corrMin = (state.settings && state.settings.clockCorrectionMinutes) || 0;
    const syncedOffsetMs = Number(state.clockOffsetMs) || 0;
    return new Date(Date.now() + syncedOffsetMs + corrMin * 60000);
  }

  function initAnalogClockFace() {
    const ticksGroup = document.getElementById("analog-ticks");
    const numsGroup = document.getElementById("analog-numbers");
    if (!ticksGroup || !numsGroup || ticksGroup.childNodes.length > 0) return;

    const svgNS = "http://www.w3.org/2000/svg";
    for (let i = 0; i < 60; i++) {
      const angle = (i * 6) * Math.PI / 180;
      const isHour = i % 5 === 0;
      const r1 = isHour ? 82 : 87;
      const r2 = 93;
      const line = document.createElementNS(svgNS, "line");
      line.setAttribute("x1", (110 + r1 * Math.sin(angle)).toFixed(1));
      line.setAttribute("y1", (110 - r1 * Math.cos(angle)).toFixed(1));
      line.setAttribute("x2", (110 + r2 * Math.sin(angle)).toFixed(1));
      line.setAttribute("y2", (110 - r2 * Math.cos(angle)).toFixed(1));
      line.setAttribute("stroke", isHour ? "#ffffff" : "rgba(255,255,255,0.65)");
      line.setAttribute("stroke-width", isHour ? "2.4" : "1.2");
      ticksGroup.appendChild(line);
    }

    for (let h = 1; h <= 12; h++) {
      const angle = (h * 30) * Math.PI / 180;
      const r = 68;
      const text = document.createElementNS(svgNS, "text");
      text.setAttribute("x", (110 + r * Math.sin(angle)).toFixed(1));
      text.setAttribute("y", (110 - r * Math.cos(angle)).toFixed(1));
      text.textContent = String(h);
      numsGroup.appendChild(text);
    }
  }

  function updateAnalogClockHands(hours, minutes, seconds) {
    if (!elHandHour || !elHandMinute || !elHandSecond) return;
    const secDeg = seconds * 6;
    const minDeg = minutes * 6 + seconds * 0.1;
    const hourDeg = ((hours % 12) * 30) + minutes * 0.5;
    elHandSecond.setAttribute("transform", "rotate(" + secDeg + " 110 110)");
    elHandMinute.setAttribute("transform", "rotate(" + minDeg + " 110 110)");
    elHandHour.setAttribute("transform", "rotate(" + hourDeg + " 110 110)");
  }

  function renderClockAndCountdown() {
    const now = getNowAdjusted();
    const hours = now.getHours();
    const minutes = now.getMinutes();
    const seconds = now.getSeconds();
    const isFriday = now.getDay() === 5;

    elClockTime.textContent = pad2(hours) + ":" + pad2(minutes);
    if (state.settings && state.settings.showSeconds) {
      elClockSeconds.textContent = ":" + pad2(seconds);
      elClockSeconds.classList.remove("hidden");
    } else {
      elClockSeconds.classList.add("hidden");
    }

    updateAnalogClockHands(hours, minutes, seconds);

    const gregOffset = (state.settings && state.settings.gregorianOffsetDays) || 0;
    const hijriOffset = (state.settings && state.settings.hijriOffsetDays) || 0;
    const gregDate = new Date(now.getTime() + gregOffset * 86400000);
    const isFridayAdj = gregDate.getDay() === 5;

    const gregShort = DAYS_ID[gregDate.getDay()] + ", " + pad2(gregDate.getDate()) + " " + MONTHS_SHORT_ID[gregDate.getMonth()] + " " + gregDate.getFullYear();
    const gregFull = DAYS_ID[gregDate.getDay()] + " " + pad2(gregDate.getDate()) + " " + MONTHS_SHORT_ID[gregDate.getMonth()] + " " + gregDate.getFullYear();
    const hijriStr = formatHijri(now, hijriOffset);

    elGregorianDate.textContent = gregShort;
    elHijriDate.textContent = hijriStr;
    if (elRoyalCombinedDate) {
      elRoyalCombinedDate.textContent = gregFull + " / " + hijriStr + "H";
    }
    if (elLabelDzuhur) {
      elLabelDzuhur.textContent = isFridayAdj ? "Waktu Jum'at" : "Dzuhur";
      elLabelDzuhur.classList.toggle("is-jumat-label", isFridayAdj);
    }

    const nowSeconds = hours * 3600 + minutes * 60 + seconds;
    updatePowerSaveMode(nowSeconds, hours, minutes);
    updateCountdownAndHighlight(nowSeconds, isFridayAdj);
    updateIqomahAndBreakPhase(nowSeconds, isFridayAdj);
  }

  function updatePowerSaveMode(nowSeconds, hours, minutes) {
    const s = state.settings || DEFAULT_STATE.settings;
    let active = false;
    let wakeLabel = "";

    if (powerSaveSimEndsAtMs > Date.now()) {
      active = true;
      const rem = Math.ceil((powerSaveSimEndsAtMs - Date.now()) / 1000);
      wakeLabel = "Simulasi Mode Senyap Hemat Energi (" + rem + " dtk)";
    } else if (s.powerSaveEnabled) {
      const startSec = parseHhmmToSeconds(s.powerSaveStartTime || "22:00");
      const durHours = Math.max(1, Math.min(18, Number(s.powerSaveDurationHours) || 5));
      if (startSec !== null) {
        const durSec = durHours * 3600;
        const endSec = (startSec + durSec) % 86400;
        if (startSec < endSec) {
          active = nowSeconds >= startSec && nowSeconds < endSec;
        } else {
          // Crosses midnight (e.g. 22:00 -> 03:00)
          active = nowSeconds >= startSec || nowSeconds < endSec;
        }
        const wakeH = Math.floor(endSec / 3600);
        const wakeM = Math.floor((endSec % 3600) / 60);
        wakeLabel = "Mode Senyap Hemat Energi • Aktif kembali pukul " + pad2(wakeH) + ":" + pad2(wakeM);
      }
    }

    if (active !== isCurrentlyPowerSaving) {
      isCurrentlyPowerSaving = active;
      if (active) {
        elMediaVideo.pause();
      }
      if (window.MasjidBridge && typeof window.MasjidBridge.setScreenDimmed === "function") {
        try { window.MasjidBridge.setScreenDimmed(active); } catch (_e) {}
      }
    }

    if (active && elPowerSaveOverlay) {
      elPowerSaveClock.textContent = pad2(hours) + ":" + pad2(minutes);
      elPowerSaveMosque.textContent = s.mosqueName || "MASJID AL-JABBAR";
      elPowerSaveStatus.textContent = wakeLabel;
      elPowerSaveOverlay.classList.remove("hidden");
    } else if (elPowerSaveOverlay) {
      elPowerSaveOverlay.classList.add("hidden");
    }
  }

  window.startPowerSaveSimulation = function (durationSec) {
    powerSaveSimEndsAtMs = Date.now() + Math.max(5, Number(durationSec) || 10) * 1000;
    renderClockAndCountdown();
  };

  // Exposed for Panel Admin TV: preview all Fadhilah Sholat cards sequentially (4s each)
  window.startFadhilahTest = function () {
    if (fadhilahTestTimer) {
      clearInterval(fadhilahTestTimer);
      fadhilahTestTimer = null;
    }
    const keys = ["subuh", "dzuhur", "jumuah", "ashar", "maghrib", "isya"];
    let idx = 0;
    fadhilahTestActive = true;
    const renderNext = function () {
      if (idx >= keys.length) {
        fadhilahTestActive = false;
        if (elFadhilahCard) elFadhilahCard.classList.add("hidden");
        clearInterval(fadhilahTestTimer);
        fadhilahTestTimer = null;
        return;
      }
      const item = FADHILAH_DATA[keys[idx]];
      if (elFadhilahBadge) elFadhilahBadge.textContent = "[UJI] " + item.title;
      if (elFadhilahBody) elFadhilahBody.textContent = item.body;
      if (elFadhilahRef) elFadhilahRef.textContent = item.ref;
      if (elFadhilahCard) elFadhilahCard.classList.remove("hidden");
      idx++;
    };
    renderNext();
    fadhilahTestTimer = setInterval(renderNext, 4500);
  };

  function formatMmSs(totalSec) {
    const clamped = Math.max(0, Math.floor(totalSec));
    const m = Math.floor(clamped / 60);
    const s = clamped % 60;
    return pad2(m) + ":" + pad2(s);
  }

  function updateIqomahAndBreakPhase(nowSeconds, isFridayAdj) {
    // 1. Check active simulation first (for admin testing)
    if (simulatedPhase) {
      const remSec = Math.ceil((simulatedPhase.endsAtMs - Date.now()) / 1000);
      if (remSec <= 0) {
        if (simulatedPhase.mode === "PREADZAN") {
          const finalKey = "sim:preadzan:0";
          if (lastAdzanBeepKey !== finalKey) {
            lastAdzanBeepKey = finalKey;
            playBeep(true);
          }
          simulatedPhase = {
            mode: "IQOMAH",
            label: simulatedPhase.label,
            totalSec: 10,
            endsAtMs: Date.now() + 10000,
            chainBreakSec: 6
          };
        } else if (simulatedPhase.mode === "IQOMAH") {
          const finalKey = "sim:" + simulatedPhase.label + ":0";
          if (lastIqomahBeepKey !== finalKey) {
            lastIqomahBeepKey = finalKey;
            playBeep(true);
          }
          if (simulatedPhase.chainBreakSec > 0) {
            simulatedPhase = {
              mode: "BREAK",
              label: simulatedPhase.label,
              totalSec: simulatedPhase.chainBreakSec,
              endsAtMs: Date.now() + simulatedPhase.chainBreakSec * 1000,
              chainBreakSec: 0
            };
          } else {
            simulatedPhase = null;
          }
        } else {
          simulatedPhase = null;
        }
      }
      if (simulatedPhase) {
        const rem = Math.max(0, Math.ceil((simulatedPhase.endsAtMs - Date.now()) / 1000));
        showPhaseOverlay(simulatedPhase.mode, simulatedPhase.label, rem, simulatedPhase.totalSec);
        return;
      }
    }

    // 2. Real automatic prayer lifecycle: Friday Khutbah OR Iqomah -> Break Sholat -> Normal
    const today = state.todaySchedule;
    const s = state.settings || DEFAULT_STATE.settings;
    if (!today) {
      hidePhaseOverlays();
      return;
    }

    // Dedicated Friday Khutbah & Sholat Jumat mode at Dzuhur time
    if (isFridayAdj && s.jumatModeEnabled) {
      const jumatSec = parseHhmmToSeconds(today.dzuhur);
      const jumatDurSec = Math.max(5, Number(s.jumatKhutbahMinutes) || 35) * 60;
      if (jumatSec !== null) {
        const elapsedJumat = nowSeconds - jumatSec;
        if (elapsedJumat >= 0 && elapsedJumat < jumatDurSec) {
          showPhaseOverlay("JUMAT", "Waktu Jum'at", jumatDurSec - elapsedJumat, jumatDurSec);
          return;
        }
      }
    }

    const iqomahSec = s.iqomahEnabled ? Math.max(1, s.iqomahMinutes || 10) * 60 : 0;
    const breakSec = s.prayerBreakEnabled ? Math.max(1, s.prayerBreakMinutes || 15) * 60 : 0;

    if (iqomahSec === 0 && breakSec === 0) {
      hidePhaseOverlays();
      return;
    }

    for (let i = 0; i < COUNTDOWN_TARGETS.length; i++) {
      const target = COUNTDOWN_TARGETS[i];
      const prayerSec = parseHhmmToSeconds(today[target.key]);
      if (prayerSec === null) continue;

      const elapsed = nowSeconds - prayerSec;
      if (elapsed >= 0 && elapsed < iqomahSec) {
        showPhaseOverlay("IQOMAH", target.label, iqomahSec - elapsed, iqomahSec);
        return;
      }
      if (elapsed >= iqomahSec && elapsed < iqomahSec + breakSec) {
        if (elapsed === iqomahSec) {
          const finalKey = target.key + ":iqomah:0";
          if (lastIqomahBeepKey !== finalKey) {
            lastIqomahBeepKey = finalKey;
            playBeep(true);
          }
        }
        showPhaseOverlay("BREAK", target.label, (iqomahSec + breakSec) - elapsed, breakSec);
        return;
      }
    }

    hidePhaseOverlays();
  }

  function showPhaseOverlay(mode, prayerLabel, remainingSec, totalSec) {
    const pct = totalSec > 0 ? Math.max(0, Math.min(100, (remainingSec / totalSec) * 100)) : 0;
    if (mode === "PREADZAN") {
      elIqomahOverlay.classList.add("hidden");
      elBreakOverlay.classList.add("hidden");
      if (elJumatOverlay) elJumatOverlay.classList.add("hidden");
      if (elPreAdzanTitle) {
        const up = String(prayerLabel || "").toUpperCase();
        elPreAdzanTitle.textContent = up.indexOf("WAKTU") === 0 ? up : ("SHOLAT " + up);
      }
      if (elPreAdzanTimer) elPreAdzanTimer.textContent = pad2(remainingSec);
      if (elPreAdzanProgress) elPreAdzanProgress.style.width = pct + "%";
      if (elPreAdzanOverlay) elPreAdzanOverlay.classList.remove("hidden");
      if (remainingSec >= 1 && remainingSec <= 10) {
        const simKey = "sim:preadzan:" + remainingSec;
        if (lastAdzanBeepKey !== simKey) {
          lastAdzanBeepKey = simKey;
          playBeep(false);
        }
      }
    } else if (mode === "JUMAT") {
      if (elPreAdzanOverlay) elPreAdzanOverlay.classList.add("hidden");
      elIqomahOverlay.classList.add("hidden");
      elBreakOverlay.classList.add("hidden");
      elMediaVideo.pause();
      const khatib = state.settings && state.settings.jumatKhatibName ? state.settings.jumatKhatibName.trim() : "";
      if (elJumatKhatibTitle) {
        elJumatKhatibTitle.textContent = khatib ? ("KHATIB: " + khatib.toUpperCase()) : "HARAP TENANG — KHUTBAH BERLANGSUNG";
      }
      if (elJumatTimer) elJumatTimer.textContent = formatMmSs(remainingSec);
      if (elJumatProgress) elJumatProgress.style.width = pct + "%";
      if (elJumatOverlay) elJumatOverlay.classList.remove("hidden");
    } else if (mode === "IQOMAH") {
      if (elPreAdzanOverlay) elPreAdzanOverlay.classList.add("hidden");
      if (elJumatOverlay) elJumatOverlay.classList.add("hidden");
      elBreakOverlay.classList.add("hidden");
      elIqomahTitle.textContent = "SHOLAT " + prayerLabel.toUpperCase();
      elIqomahTimer.textContent = formatMmSs(remainingSec);
      elIqomahProgress.style.width = pct + "%";

      // Show Full-Screen Fadhilah Sholat + Kitab Reference after Adzan until Iqomah!
      const sCfg = state.settings || DEFAULT_STATE.settings;
      if (elIqomahFadhilahBox) {
        if (sCfg.fadhilahEnabled) {
          const pKey = String(prayerLabel || "dzuhur").toLowerCase().replace("'", "");
          const fKey = pKey.indexOf("jum") >= 0 ? "jumuah" : (FADHILAH_DATA[pKey] ? pKey : "dzuhur");
          const fItem = FADHILAH_DATA[fKey];
          elIqomahFadhilahTitle.textContent = fItem.title;
          elIqomahFadhilahBody.textContent = fItem.body;
          elIqomahFadhilahRef.textContent = fItem.ref;
          elIqomahFadhilahBox.classList.remove("hidden");
        } else {
          elIqomahFadhilahBox.classList.add("hidden");
        }
      }

      elIqomahOverlay.classList.remove("hidden");

      // Beep during the last 10 seconds before Iqomah (10..1)
      if (remainingSec >= 1 && remainingSec <= 10) {
        const iqKey = prayerLabel + ":iqomah:" + remainingSec;
        if (lastIqomahBeepKey !== iqKey) {
          lastIqomahBeepKey = iqKey;
          playBeep(false);
        }
        elIqomahTimer.classList.add("beep-pulse");
      } else {
        elIqomahTimer.classList.remove("beep-pulse");
      }
    } else {
      if (elPreAdzanOverlay) elPreAdzanOverlay.classList.add("hidden");
      if (elJumatOverlay) elJumatOverlay.classList.add("hidden");
      elIqomahOverlay.classList.add("hidden");
      elBreakTitle.textContent = "SEDANG MELAKSANAKAN SHOLAT " + prayerLabel.toUpperCase();
      elBreakTimer.textContent = formatMmSs(remainingSec);
      elBreakProgress.style.width = pct + "%";
      elBreakOverlay.classList.remove("hidden");
    }
  }

  function hidePhaseOverlays() {
    elIqomahOverlay.classList.add("hidden");
    elBreakOverlay.classList.add("hidden");
    if (elJumatOverlay) elJumatOverlay.classList.add("hidden");
    if (elPreAdzanOverlay && (!simulatedPhase || simulatedPhase.mode !== "PREADZAN")) {
      // Pre-Adzan visibility is controlled by updateCountdownAndHighlight when not simulating
    }
  }

  // Exposed for TV Admin Panel test simulation
  window.startPrayerPhaseSimulation = function (mode, durationSec, prayerLabel) {
    const sec = Math.max(5, Number(durationSec) || 10);
    const normalized = mode === "PREADZAN" ? "PREADZAN"
      : (mode === "JUMAT" ? "JUMAT" : (mode === "BREAK" ? "BREAK" : "IQOMAH"));
    simulatedPhase = {
      mode: normalized,
      label: normalized === "JUMAT" ? "Waktu Jum'at" : (prayerLabel || "Dzuhur"),
      totalSec: sec,
      endsAtMs: Date.now() + sec * 1000,
      chainBreakSec: normalized === "IQOMAH" ? 8 : 0
    };
    renderClockAndCountdown();
  };

  window.stopPrayerPhaseSimulation = function () {
    simulatedPhase = null;
    hidePhaseOverlays();
  };

  function updateCountdownAndHighlight(nowSeconds, isFriday) {
    const today = state.todaySchedule;
    const tomorrow = state.tomorrowSchedule;

    if (!today) {
      elCountdownLabel.textContent = "Jadwal";
      elCountdownTimer.textContent = "--:--:--";
      if (elRoyalCountdownLabel) elRoyalCountdownLabel.textContent = "Jadwal";
      if (elRoyalCountdownTimer) elRoyalCountdownTimer.textContent = "--:--:--";
      return;
    }

    let nextTarget = null;
    let diffSeconds = 0;

    for (let i = 0; i < COUNTDOWN_TARGETS.length; i++) {
      const target = COUNTDOWN_TARGETS[i];
      const targetSec = parseHhmmToSeconds(today[target.key]);
      if (targetSec !== null && targetSec > nowSeconds) {
        nextTarget = target;
        diffSeconds = targetSec - nowSeconds;
        break;
      }
    }

    // If all today's prayers have passed, count down to tomorrow's Subuh
    if (!nextTarget) {
      const subuhStr = (tomorrow && tomorrow.subuh) ? tomorrow.subuh : today.subuh;
      const subuhSec = parseHhmmToSeconds(subuhStr);
      nextTarget = { key: "subuh", label: "Subuh" };
      diffSeconds = subuhSec !== null ? (86400 - nowSeconds + subuhSec) : 0;
    }

    const displayLabel = (nextTarget.key === "dzuhur" && isFriday) ? "Waktu Jum'at" : nextTarget.label;
    const h = Math.floor(diffSeconds / 3600);
    const m = Math.floor((diffSeconds % 3600) / 60);
    const s = diffSeconds % 60;
    const timerStr = "-" + pad2(h) + ":" + pad2(m) + ":" + pad2(s);

    elCountdownLabel.textContent = displayLabel;
    elCountdownTimer.textContent = timerStr;
    if (elRoyalCountdownLabel) elRoyalCountdownLabel.textContent = displayLabel;
    if (elRoyalCountdownTimer) elRoyalCountdownTimer.textContent = timerStr;

    // Auto-play Tarhim N minutes (default 18 min) before Adzan, stop cleanly when 10s Pre-Adzan countdown begins
    const tarhimCfg = state.settings || DEFAULT_STATE.settings;
    const tarhimLeadSec = Math.max(1, Number(tarhimCfg.tarhimLeadMinutes) || 18) * 60;
    if (isCurrentlyPowerSaving) {
      if (isTarhimPlaying) stopTarhim();
    } else if (tarhimCfg.tarhimEnabled && !simulatedPhase) {
      if (diffSeconds <= tarhimLeadSec && diffSeconds > 10) {
        const tKey = (today.date || "") + ":" + nextTarget.key;
        if (lastTarhimPrayerKey !== tKey) {
          lastTarhimPrayerKey = tKey;
          startTarhim("Tarhim • Menjelang " + displayLabel);
        }
      } else if (diffSeconds <= 10 && isTarhimPlaying) {
        stopTarhim();
      }
    }

    // Beep & Full-Screen 10-Second Pre-Adzan Countdown Overlay (10..1 seconds before Adzan)
    const countdownPill = document.getElementById("countdown-pill");
    if (diffSeconds >= 1 && diffSeconds <= 10) {
      const beepKey = nextTarget.key + ":" + diffSeconds;
      if (lastAdzanBeepKey !== beepKey) {
        lastAdzanBeepKey = beepKey;
        playBeep(false);
      }
      if (countdownPill) countdownPill.classList.add("beep-alert");
      if (elRoyalCountdownPill) elRoyalCountdownPill.classList.add("beep-alert");
      if (!simulatedPhase && elPreAdzanOverlay) {
        const upLabel = displayLabel.toUpperCase();
        elPreAdzanTitle.textContent = upLabel.indexOf("WAKTU") === 0 ? upLabel : ("SHOLAT " + upLabel);
        elPreAdzanTimer.textContent = pad2(diffSeconds);
        elPreAdzanProgress.style.width = ((diffSeconds / 10) * 100) + "%";
        elPreAdzanOverlay.classList.remove("hidden");
      }
    } else {
      if (countdownPill) countdownPill.classList.remove("beep-alert");
      if (elRoyalCountdownPill) elRoyalCountdownPill.classList.remove("beep-alert");
      if ((!simulatedPhase || simulatedPhase.mode !== "PREADZAN") && elPreAdzanOverlay) {
        elPreAdzanOverlay.classList.add("hidden");
      }
    }

    // Before Adzan: keep floating Fadhilah card hidden (Fadhilah now displays full-screen after Adzan until Iqomah)
    if (!fadhilahTestActive && elFadhilahCard) {
      elFadhilahCard.classList.add("hidden");
    }

    // Check exact Adzan moment (diffSeconds === 0 on any compulsory prayer)
    for (let i = 0; i < COUNTDOWN_TARGETS.length; i++) {
      const t = COUNTDOWN_TARGETS[i];
      const tSec = parseHhmmToSeconds(today[t.key]);
      if (tSec !== null && nowSeconds === tSec) {
        const finalKey = t.key + ":0";
        if (lastAdzanBeepKey !== finalKey) {
          lastAdzanBeepKey = finalKey;
          playBeep(true);
        }
      }
    }

    // Highlight active next prayer column
    const cols = document.querySelectorAll(".prayer-col");
    for (let i = 0; i < cols.length; i++) {
      const col = cols[i];
      if (col.getAttribute("data-prayer") === nextTarget.key) {
        col.classList.add("is-active");
      } else {
        col.classList.remove("is-active");
      }
    }
  }

  function applySettingsAndSchedule() {
    const s = state.settings || DEFAULT_STATE.settings;
    const mosqueName = s.mosqueName || "MASJID AL-JABBAR";
    elMosqueName.textContent = mosqueName;
    elMosqueAddress.textContent = s.mosqueAddress || "";

    // Theme 2 Mosque Name (first word yellow accent, remaining white — matches photo)
    if (elRoyalMosqueName) {
      const parts = mosqueName.trim().split(/\s+/);
      const firstWord = parts[0] || "Masjid";
      const restWords = parts.slice(1).join(" ");
      elRoyalMosqueName.innerHTML =
        '<span class="royal-name-accent">' + escapeHtml(firstWord) + '</span>' +
        (restWords ? ' <span class="royal-name-main">' + escapeHtml(restWords) + '</span>' : '');
    }
    if (elRoyalMosqueAddress) {
      elRoyalMosqueAddress.textContent = s.mosqueAddress || "";
    }

    // Apply Custom Mosque Logo if set
    const logoUrl = state.logoUrl || null;
    if (logoUrl) {
      if (elHeaderLogoImg) {
        elHeaderLogoImg.src = logoUrl;
        elHeaderLogoImg.classList.remove("hidden");
      }
      if (elRoyalLogoImg && elRoyalDefaultEmblem) {
        elRoyalLogoImg.src = logoUrl;
        elRoyalLogoImg.classList.remove("hidden");
        elRoyalDefaultEmblem.classList.add("hidden");
      }
    } else {
      if (elHeaderLogoImg) elHeaderLogoImg.classList.add("hidden");
      if (elRoyalLogoImg && elRoyalDefaultEmblem) {
        elRoyalLogoImg.classList.add("hidden");
        elRoyalDefaultEmblem.classList.remove("hidden");
      }
    }

    // Apply Display Theme & Color Palette (also supports ?theme=royal&palette=emerald in browser preview)
    const urlParams = new URLSearchParams(window.location.search);
    const themeParam = (urlParams.get("theme") || "").toUpperCase();
    const activeTheme = (themeParam === "ROYAL" || themeParam === "ROYAL_ANALOG")
      ? "ROYAL_ANALOG"
      : (s.displayTheme || "AL_JABBAR");

    const paletteParam = (urlParams.get("palette") || "").toUpperCase();
    const activePalette = normalizePalette(paletteParam || s.colorPalette || "DEFAULT");

    if (elApp) {
      elApp.classList.remove(
        "theme-al-jabbar",
        "theme-royal-analog",
        "palette-default",
        "palette-emerald-gold",
        "palette-royal-blue",
        "palette-maroon-gold",
        "palette-teal-dark",
        "transition-fade",
        "transition-slide-left",
        "transition-slide-up",
        "transition-zoom",
        "transition-flip"
      );
      elApp.classList.add(activeTheme === "ROYAL_ANALOG" ? "theme-royal-analog" : "theme-al-jabbar");
      elApp.classList.add("palette-" + activePalette.toLowerCase().replace("_", "-"));
      const transStyle = (s.slideTransitionStyle || "FADE").toLowerCase().replace("_", "-");
      elApp.classList.add("transition-" + transStyle);
    }
    applyAnalogClockPalette(activePalette);

    if (s.muadzinMode) {
      elMuadzinPill.classList.remove("hidden");
    } else {
      elMuadzinPill.classList.add("hidden");
    }

    updateAudioIcon(!!s.audioMuted);
    elMediaVideo.muted = !!s.audioMuted;

    const sch = state.todaySchedule;
    if (sch) {
      document.getElementById("time-imsak").textContent = sch.imsak || "--:--";
      document.getElementById("time-subuh").textContent = sch.subuh || "--:--";
      document.getElementById("time-syuruq").textContent = sch.syuruq || "--:--";
      document.getElementById("time-dzuhur").textContent = sch.dzuhur || "--:--";
      document.getElementById("time-ashar").textContent = sch.ashar || "--:--";
      document.getElementById("time-maghrib").textContent = sch.maghrib || "--:--";
      document.getElementById("time-isya").textContent = sch.isya || "--:--";
    }

    // Sync status indicator
    if (state.syncStatusText) {
      elSyncText.textContent = state.syncStatusText;
      elSyncPill.classList.remove("hidden");
    } else {
      elSyncPill.classList.add("hidden");
    }
  }

  function updateAudioIcon(muted) {
    if (muted) {
      elIconMuted.classList.remove("hidden");
      elIconUnmuted.classList.add("hidden");
    } else {
      elIconMuted.classList.add("hidden");
      elIconUnmuted.classList.remove("hidden");
    }
  }

  function applyAnnouncements() {
    const todayStr = formatDateYmd(getNowAdjusted());
    const active = (state.announcements || []).filter(function (a) {
      if (!a.isActive) return false;
      if (a.startDate && todayStr < a.startDate) return false;
      if (a.endDate && todayStr > a.endDate) return false;
      return true;
    });

    const tickerItems = active.filter(function (a) {
      return !a.displayMode || a.displayMode === "TICKER";
    });
    const cardItems = active.filter(function (a) {
      return a.displayMode === "CARD";
    });

    // Running ticker text
    const combinedText = tickerItems.length > 0
      ? tickerItems.map(function (a) { return a.body; }).join("   •   ")
      : DEFAULT_STATE.announcements[0].body;

    elTickerContent.textContent = combinedText;

    // Adjust scroll duration smoothly based on text length and configured speed
    const speed = (state.settings && state.settings.tickerSpeedPxPerSec) || 65;
    const estPx = Math.max(1200, combinedText.length * 16 + window.innerWidth);
    const durationSec = Math.max(16, Math.round(estPx / speed));
    elTickerTrack.style.animation = "none";
    void elTickerTrack.offsetWidth; // trigger reflow
    elTickerTrack.style.animation = "ticker-scroll " + durationSec + "s linear infinite";

    // Card announcements rotation
    if (cardAnnouncementTimer) {
      clearInterval(cardAnnouncementTimer);
      cardAnnouncementTimer = null;
    }

    if (cardItems.length === 0) {
      elAnnCard.classList.add("hidden");
    } else {
      cardAnnouncementIndex = 0;
      const showCard = function () {
        const item = cardItems[cardAnnouncementIndex % cardItems.length];
        elAnnCardTitle.textContent = item.title || "Pengumuman";
        elAnnCardBody.textContent = item.body || "";
        elAnnCard.classList.remove("hidden");
        cardAnnouncementIndex++;
      };
      showCard();
      if (cardItems.length > 1) {
        cardAnnouncementTimer = setInterval(showCard, 12000);
      }
    }
  }

  function renderSlideIndicators(total, activeIdx) {
    if (!elSlideIndicators) return;
    if (total <= 1) {
      elSlideIndicators.classList.add("hidden");
      elSlideIndicators.innerHTML = "";
      return;
    }
    elSlideIndicators.classList.remove("hidden");
    let html = "";
    for (let i = 0; i < total; i++) {
      html += '<span class="slide-dot' + (i === activeIdx ? ' active' : '') + '"></span>';
    }
    elSlideIndicators.innerHTML = html;
  }

  function startPlaylist() {
    if (playlistTimer) {
      clearTimeout(playlistTimer);
      playlistTimer = null;
    }
    if (posterIntervalTimer) {
      clearTimeout(posterIntervalTimer);
      posterIntervalTimer = null;
    }
    elMediaVideo.pause();
    elMediaVideo.classList.remove("active");

    const sCam = state.settings || DEFAULT_STATE.settings;
    const camActive = !!sCam.cameraDisplayEnabled;
    if (document.documentElement) document.documentElement.classList.toggle("camera-active", camActive);
    if (document.body) document.body.classList.toggle("camera-active", camActive);
    if (elApp) elApp.classList.toggle("camera-active", camActive);
    if (camActive) {
      if (elApp) elApp.classList.toggle("pure-fullscreen-slide", sCam.cameraDisplayMode === "FULL_SCREEN_PURE");
      renderSlideIndicators(0, 0);
      return;
    }

    const list = state.playlistMedia || [];
    if (list.length === 0) {
      renderSlideIndicators(0, 0);
      showImage("default-mosque.jpg");
      return;
    }

    const intervalMin = (state.settings && Number(state.settings.posterIntervalMinutes)) || 0;
    playlistIndex = 0;
    if (intervalMin > 0) {
      // Scheduled interval mode: run 1 pass now, then return to default mosque background and wait intervalMin minutes
      singlePassRemaining = list.length;
    } else {
      singlePassRemaining = 0; // continuous loop
    }
    playCurrentMedia();
  }

  function advancePlaylist() {
    const list = state.playlistMedia || [];
    if (list.length === 0) {
      renderSlideIndicators(0, 0);
      showImage("default-mosque.jpg");
      return;
    }

    const intervalMin = (state.settings && Number(state.settings.posterIntervalMinutes)) || 0;
    if (intervalMin > 0 && singlePassRemaining > 0) {
      singlePassRemaining--;
      if (singlePassRemaining <= 0) {
        // Finished 1 full poster pass -> return calmly to default mosque wallpaper until next interval
        elMediaVideo.pause();
        elMediaVideo.classList.remove("active");
        renderSlideIndicators(0, 0);
        showImage("default-mosque.jpg");
        posterIntervalTimer = setTimeout(function () {
          playlistIndex = 0;
          singlePassRemaining = list.length;
          playCurrentMedia();
        }, intervalMin * 60 * 1000);
        return;
      }
    }

    playlistIndex = (playlistIndex + 1) % list.length;
    playCurrentMedia();
  }

  function playCurrentMedia() {
    const list = state.playlistMedia || [];
    if (list.length === 0) {
      renderSlideIndicators(0, 0);
      showImage("default-mosque.jpg");
      return;
    }

    const currentIdx = playlistIndex % list.length;
    renderSlideIndicators(list.length, currentIdx);
    const item = list[currentIdx];
    const fitMode = item.displayFitMode || "CENTER_SCREEN";
    const durationMs = Math.max(3, item.durationSec || (state.settings && state.settings.defaultSlideDurationSec) || 10) * 1000;

    if (item.mediaType === "VIDEO") {
      if (elApp) elApp.classList.toggle("pure-fullscreen-slide", fitMode === "FULL_SCREEN_PURE");
      elMediaBlurBg.classList.add("hidden");
      elMediaImgA.classList.remove("active");
      elMediaImgB.classList.remove("active");
      elMediaVideo.classList.remove("poster-full-safe", "poster-full-pure", "poster-center-safe", "poster-contain");
      elMediaVideo.classList.add(
        fitMode === "FULL_SCREEN_PURE" ? "poster-full-pure"
          : (fitMode === "FULL_SCREEN" ? "poster-full-safe" : "poster-center-safe")
      );
      elMediaVideo.src = item.url;
      elMediaVideo.muted = !!(state.settings && state.settings.audioMuted);
      elMediaVideo.onended = function () {
        advancePlaylist();
      };
      elMediaVideo.onerror = function () {
        playlistTimer = setTimeout(advancePlaylist, 1500);
      };
      elMediaVideo.classList.add("active");
      const playPromise = elMediaVideo.play();
      if (playPromise && typeof playPromise.catch === "function") {
        playPromise.catch(function () {
          playlistTimer = setTimeout(advancePlaylist, 2000);
        });
      }
    } else {
      elMediaVideo.pause();
      elMediaVideo.classList.remove("active");
      showImage(item.url, fitMode);
      const intervalMin = (state.settings && Number(state.settings.posterIntervalMinutes)) || 0;
      if (list.length > 1 || intervalMin > 0) {
        playlistTimer = setTimeout(advancePlaylist, durationMs);
      }
    }
  }

  // Exposed for Panel Admin TV: immediately test poster slideshow from a given index
  window.testPosterSlideshow = function (startIndex) {
    if (playlistTimer) { clearTimeout(playlistTimer); playlistTimer = null; }
    if (posterIntervalTimer) { clearTimeout(posterIntervalTimer); posterIntervalTimer = null; }
    const list = state.playlistMedia || [];
    if (list.length === 0) {
      showImage("default-mosque.jpg", null);
      return;
    }
    playlistIndex = Math.max(0, Number(startIndex) || 0) % list.length;
    const intervalMin = (state.settings && Number(state.settings.posterIntervalMinutes)) || 0;
    singlePassRemaining = intervalMin > 0 ? list.length : 0;
    playCurrentMedia();
  };

  // Exposed for Panel Admin TV: immediately preview/test an announcement on screen
  window.testAnnouncementPreview = function (title, body, displayMode) {
    if (testAnnouncementTimer) {
      clearTimeout(testAnnouncementTimer);
      testAnnouncementTimer = null;
    }
    if (displayMode === "CARD") {
      elAnnCardTitle.textContent = title || "Informasi Masjid";
      elAnnCardBody.textContent = body || "";
      elAnnCard.classList.remove("hidden");
      testAnnouncementTimer = setTimeout(function () {
        applyAnnouncements();
      }, 12000);
    } else {
      elTickerContent.textContent = "[UJI PENGUMUMAN] " + (title ? title + ": " : "") + (body || "");
      elTickerTrack.style.animation = "none";
      void elTickerTrack.offsetWidth;
      elTickerTrack.style.animation = "ticker-scroll 18s linear infinite";
      testAnnouncementTimer = setTimeout(function () {
        applyAnnouncements();
      }, 18000);
    }
  };

  function showImage(src, fitMode) {
    const nextEl = activeImageLayer === "a" ? elMediaImgB : elMediaImgA;
    const prevEl = activeImageLayer === "a" ? elMediaImgA : elMediaImgB;

    nextEl.onload = function () {
      nextEl.classList.remove("poster-contain", "poster-full-safe", "poster-full-pure", "poster-center-safe");
      if (src === "default-mosque.jpg" || !fitMode) {
        // Default full-bleed mosque background
        if (elApp) elApp.classList.remove("pure-fullscreen-slide");
        elMediaBlurBg.classList.add("hidden");
      } else if (fitMode === "FULL_SCREEN_PURE") {
        // Full Screen Penuh 100% layar TV tanpa Header & Footer
        if (elApp) elApp.classList.add("pure-fullscreen-slide");
        nextEl.classList.add("poster-full-pure");
        elMediaBlurBg.classList.add("hidden");
      } else if (fitMode === "FULL_SCREEN") {
        // Maksimal Full Screen between Header & Footer Prayer Schedule
        if (elApp) elApp.classList.remove("pure-fullscreen-slide");
        nextEl.classList.add("poster-full-safe");
        elMediaBlurBg.classList.add("hidden");
      } else {
        // Screen Tengah (CENTER_SCREEN): uncropped poster with ambient blur backdrop
        if (elApp) elApp.classList.remove("pure-fullscreen-slide");
        nextEl.classList.add("poster-center-safe");
        elMediaBlurBg.src = src;
        elMediaBlurBg.classList.remove("hidden");
      }

      nextEl.classList.add("active");
      prevEl.classList.remove("active");
      activeImageLayer = activeImageLayer === "a" ? "b" : "a";
    };
    nextEl.onerror = function () {
      if (src !== "default-mosque.jpg") {
        showImage("default-mosque.jpg", null);
      }
    };
    nextEl.src = src;
  }

  function loadStateFromBridge() {
    try {
      if (window.MasjidBridge && typeof window.MasjidBridge.getDisplayState === "function") {
        const raw = window.MasjidBridge.getDisplayState();
        if (raw) {
          const parsed = JSON.parse(raw);
          state = Object.assign({}, DEFAULT_STATE, parsed);
        }
      }
    } catch (e) {
      console.error("Failed loading MasjidBridge state:", e);
    }

    applySettingsAndSchedule();
    applyAnnouncements();
    startPlaylist();
    renderClockAndCountdown();
  }

  // Called by Android TV Receiver after atomic commit or status change
  window.onMasjidDataUpdated = function () {
    loadStateFromBridge();
  };

  window.onMasjidSyncStatus = function (statusText) {
    state.syncStatusText = statusText || null;
    if (state.syncStatusText) {
      elSyncText.textContent = state.syncStatusText;
      elSyncPill.classList.remove("hidden");
    } else {
      elSyncPill.classList.add("hidden");
    }
  };

  // Interactive mute toggle (useful in preview or touchscreen TV)
  elBtnMute.addEventListener("click", function () {
    if (!state.settings) state.settings = {};
    state.settings.audioMuted = !state.settings.audioMuted;
    updateAudioIcon(state.settings.audioMuted);
    elMediaVideo.muted = state.settings.audioMuted;
  });

  // Copyright badge click opens native TV Admin Panel (PIN 369) inside Android TV WebView
  const elCopyrightBadge = document.getElementById("copyright-badge");
  if (elCopyrightBadge) {
    elCopyrightBadge.addEventListener("click", function () {
      if (window.MasjidBridge && typeof window.MasjidBridge.openTvAdminPanel === "function") {
        window.MasjidBridge.openTvAdminPanel();
      } else {
        alert(
          "Masjid Digital — © adhe.weliington\n\n" +
          "Panel Admin TV (PIN: 369) tersedia di aplikasi Android TV Receiver.\n" +
          "Support & Donasi Pengembangan Sistem:\n" +
          "WhatsApp: 0899 0615 120\n" +
          "Email: adhe.bosqu@gmail.com"
        );
      }
    });
  }

  function normalizePalette(raw) {
    switch (String(raw || "").toUpperCase()) {
      case "EMERALD":
      case "EMERALD_GOLD": return "EMERALD_GOLD";
      case "ROYAL":
      case "ROYAL_BLUE": return "ROYAL_BLUE";
      case "MAROON":
      case "MAROON_GOLD": return "MAROON_GOLD";
      case "TEAL":
      case "TEAL_DARK": return "TEAL_DARK";
      default: return "DEFAULT";
    }
  }

  function applyAnalogClockPalette(palette) {
    const paletteColors = {
      DEFAULT: { bezel: "#094a99", stroke: "#3b82f6", s0: "#0e5bb5", s1: "#073d82", s2: "#052a5c" },
      ROYAL_BLUE: { bezel: "#094a99", stroke: "#3b82f6", s0: "#0e5bb5", s1: "#073d82", s2: "#052a5c" },
      EMERALD_GOLD: { bezel: "#0f5c36", stroke: "#facc15", s0: "#157a3c", s1: "#0b4a28", s2: "#062e18" },
      MAROON_GOLD: { bezel: "#7f1d1d", stroke: "#f59e0b", s0: "#991b1b", s1: "#5c1111", s2: "#3d0909" },
      TEAL_DARK: { bezel: "#0b4f54", stroke: "#38bdf8", s0: "#0d7377", s1: "#083d42", s2: "#052629" }
    };
    const c = paletteColors[palette] || paletteColors.DEFAULT;
    const svg = document.getElementById("analog-clock-svg");
    if (!svg) return;
    const circles = svg.querySelectorAll("circle");
    if (circles.length > 0) {
      circles[0].setAttribute("fill", c.bezel);
      circles[0].setAttribute("stroke", c.stroke);
    }
    const stops = svg.querySelectorAll("#royalDialGrad stop");
    if (stops.length >= 3) {
      stops[0].setAttribute("stop-color", c.s0);
      stops[1].setAttribute("stop-color", c.s1);
      stops[2].setAttribute("stop-color", c.s2);
    }
  }

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;");
  }

  // Boot
  initAnalogClockFace();
  loadStateFromBridge();
  setInterval(renderClockAndCountdown, 1000);
})();
