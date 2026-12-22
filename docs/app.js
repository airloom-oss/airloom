(function () {
  const STORAGE_KEY = "airloom_account_v1";
  const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

  function generateAccessCode(length = 6) {
    const bytes = new Uint8Array(length);
    if (window.crypto && window.crypto.getRandomValues) {
      window.crypto.getRandomValues(bytes);
    } else {
      for (let i = 0; i < length; i++) {
        bytes[i] = Math.floor(Math.random() * 256);
      }
    }
    let out = "";
    for (let i = 0; i < length; i++) {
      out += CODE_ALPHABET[bytes[i] % CODE_ALPHABET.length];
    }
    return out;
  }

  function loadAccount() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  }

  function saveAccount(account) {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(account));
  }

  function clearAccount() {
    localStorage.removeItem(STORAGE_KEY);
  }

  // Mobile hamburger navigation
  const menuBtn = document.querySelector("[data-menu-toggle]");
  const navLinks = document.querySelector("[data-nav-links]");
  if (menuBtn && navLinks) {
    menuBtn.addEventListener("click", () => {
      const isOpen = navLinks.classList.toggle("open");
      menuBtn.setAttribute("aria-expanded", String(isOpen));
    });
  }

  // EULA modal wiring
  const eulaModal = document.querySelector("[data-eula-modal]");
  document.querySelectorAll("[data-open-eula]").forEach((el) => {
    el.addEventListener("click", (ev) => {
      ev.preventDefault();
      if (eulaModal) eulaModal.classList.add("open");
    });
  });
  document.querySelectorAll("[data-close-eula]").forEach((el) => {
    el.addEventListener("click", () => {
      if (eulaModal) eulaModal.classList.remove("open");
    });
  });
  if (eulaModal) {
    eulaModal.addEventListener("click", (ev) => {
      if (ev.target === eulaModal) eulaModal.classList.remove("open");
    });
  }

  // Auth page (/auth/sign-up/)
  const authForm = document.querySelector("[data-auth-form]");
  if (authForm) {
    const modeTabs = document.querySelectorAll("[data-auth-tab]");
    const signUpOnly = document.querySelectorAll("[data-signup-only]");
    const errorBox = document.querySelector("[data-auth-error]");
    const submitBtn = document.querySelector("[data-auth-submit]");
    const subtitle = document.querySelector("[data-auth-subtitle]");
    let mode = window.location.hash === "#sign-in" ? "signin" : "signup";

    function showError(msg) {
      if (!errorBox) return;
      errorBox.textContent = msg;
      errorBox.classList.remove("hidden");
    }

    function clearError() {
      if (!errorBox) return;
      errorBox.textContent = "";
      errorBox.classList.add("hidden");
    }

    function applyMode(nextMode) {
      mode = nextMode;
      clearError();
      modeTabs.forEach((tab) => {
        tab.classList.toggle("active", tab.dataset.authTab === mode);
      });
      signUpOnly.forEach((el) => {
        el.classList.toggle("hidden", mode !== "signup");
      });
      if (submitBtn) {
        submitBtn.textContent = mode === "signup" ? "Continue" : "Sign in";
      }
      if (subtitle) {
        subtitle.textContent =
          mode === "signup"
            ? "Create your Airloom account to get your offline access code"
            : "Sign in to view your access code";
      }
    }

    modeTabs.forEach((tab) => {
      tab.addEventListener("click", () => applyMode(tab.dataset.authTab));
    });
    applyMode(mode);

    authForm.addEventListener("submit", (ev) => {
      ev.preventDefault();
      clearError();

      const email = (authForm.email?.value || "").trim();
      const password = authForm.password?.value || "";

      if (!email || !email.includes("@")) {
        showError("Please enter a valid email address.");
        return;
      }
      if (password.length < 6) {
        showError("Password must be at least 6 characters.");
        return;
      }

      if (mode === "signup") {
        const username = (authForm.username?.value || "").trim();
        const retype = authForm.retypePassword?.value || "";
        const agreed = Boolean(authForm.eula?.checked);

        if (username.length < 2) {
          showError("Please choose a username (at least 2 characters).");
          return;
        }
        if (password !== retype) {
          showError("Passwords do not match.");
          return;
        }
        if (!agreed) {
          showError("Please agree to the EULA agreement to continue.");
          return;
        }

        saveAccount({
          email,
          username,
          accessCode: generateAccessCode(6),
          createdAt: new Date().toISOString(),
        });
      } else {
        const existing = loadAccount();
        if (existing && existing.email.toLowerCase() === email.toLowerCase()) {
          saveAccount(existing);
        } else {
          // Static GitHub Pages preview fallback
          const fallbackName = email.split("@")[0].replace(/[^a-zA-Z0-9_]/g, "_") || "user";
          saveAccount({
            email,
            username: fallbackName,
            accessCode: generateAccessCode(6),
            createdAt: new Date().toISOString(),
          });
        }
      }

      window.location.href = "../../app/";
    });
  }

  // Dashboard page (/app/)
  const dashboardRoot = document.querySelector("[data-dashboard]");
  if (dashboardRoot) {
    let account = loadAccount();
    if (!account) {
      // Seed a preview profile so visitors inspecting /app/ directly see the dashboard layout
      account = {
        email: "john.doe@example.com",
        username: "John Doe",
        accessCode: "A1BCD4",
        isPreview: true,
      };
    }

    const welcomeEl = document.querySelector("[data-welcome-name]");
    const avatarEl = document.querySelector("[data-user-avatar]");
    const codeEl = document.querySelector("[data-access-code]");
    const previewBanner = document.querySelector("[data-preview-banner]");
    const copyBtn = document.querySelector("[data-copy-code]");
    const regenBtn = document.querySelector("[data-regen-code]");
    const signOutBtn = document.querySelector("[data-sign-out]");
    const copyStatus = document.querySelector("[data-copy-status]");

    function renderAccount() {
      if (welcomeEl) welcomeEl.textContent = account.username;
      if (avatarEl) avatarEl.textContent = (account.username || "A").slice(0, 1).toUpperCase();
      if (codeEl) codeEl.textContent = account.accessCode;
      if (previewBanner) previewBanner.classList.toggle("hidden", !account.isPreview);
    }

    renderAccount();

    if (copyBtn) {
      copyBtn.addEventListener("click", async () => {
        try {
          await navigator.clipboard.writeText(account.accessCode);
          if (copyStatus) {
            copyStatus.textContent = "Copied access code " + account.accessCode + " to clipboard.";
            copyStatus.classList.remove("hidden");
            setTimeout(() => copyStatus.classList.add("hidden"), 2500);
          }
        } catch {
          if (copyStatus) {
            copyStatus.textContent = "Select and copy: " + account.accessCode;
            copyStatus.classList.remove("hidden");
          }
        }
      });
    }

    if (regenBtn) {
      regenBtn.addEventListener("click", () => {
        account = { ...account, accessCode: generateAccessCode(6), isPreview: false };
        saveAccount(account);
        renderAccount();
      });
    }

    if (signOutBtn) {
      signOutBtn.addEventListener("click", () => {
        clearAccount();
        window.location.href = "../auth/sign-up/";
      });
    }
  }
})();
