(function () {
  const STORAGE_KEY = "airloom_account_v1";
  const API_BASE = (
    window.AIRLOOM_AUTH_API_BASE ||
    document.querySelector('meta[name="airloom-auth-api"]')?.content ||
    "/api/v1"
  ).replace(/\/$/, "");

  async function authRequest(path, { token, ...options } = {}) {
    const headers = new Headers(options.headers || {});
    if (options.body) headers.set("Content-Type", "application/json");
    if (token) headers.set("Authorization", `Bearer ${token}`);
    let response;
    try {
      response = await fetch(`${API_BASE}${path}`, { ...options, headers });
    } catch {
      throw new Error("Cannot reach the Airloom account service. Check the API URL and connection.");
    }
    const body = response.status === 204 ? null : await response.json().catch(() => null);
    if (!response.ok) {
      const detail = Array.isArray(body?.detail)
        ? body.detail.map((item) => item?.msg).filter(Boolean).join(" ")
        : body?.detail;
      throw new Error(detail || `Account request failed (${response.status}).`);
    }
    return body;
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

    authForm.addEventListener("submit", async (ev) => {
      ev.preventDefault();
      clearError();

      const email = (authForm.email?.value || "").trim();
      const password = authForm.password?.value || "";

      if (!email || !email.includes("@")) {
        showError("Please enter a valid email address.");
        return;
      }
      if (password.length < 8) {
        showError("Password must be at least 8 characters.");
        return;
      }

      let payload;
      if (mode === "signup") {
        const username = (authForm.username?.value || "").trim();
        const retype = authForm.retypePassword?.value || "";
        const agreed = Boolean(authForm.eula?.checked);

        if (username.length < 2) {
          showError("Please choose a username (at least 2 characters).");
          return;
        }
        if (username.length > 32 || !/^[A-Za-z0-9_-]+$/.test(username)) {
          showError("Use 2–32 letters, numbers, underscores, or hyphens for your username.");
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

        payload = {
          endpoint: "/auth/register",
          body: { email, username, password, accepted_eula: agreed },
        };
      } else {
        payload = { endpoint: "/auth/login", body: { email, password } };
      }

      submitBtn.disabled = true;
      try {
        const result = await authRequest(payload.endpoint, {
          method: "POST",
          body: JSON.stringify(payload.body),
        });
        saveAccount({
          email: result.user.email,
          username: result.user.username,
          accessCode: result.user.access_code,
          createdAt: result.user.created_at,
          token: result.access_token,
        });
        window.location.href = "../../app/";
      } catch (error) {
        showError(error.message || "Account request failed.");
      } finally {
        submitBtn.disabled = false;
      }
    });
  }

  // Dashboard page (/app/)
  const dashboardRoot = document.querySelector("[data-dashboard]");
  if (dashboardRoot) {
    const savedAccount = loadAccount();
    let account = savedAccount?.token ? savedAccount : null;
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

    function showDashboardMessage(message, success = false) {
      if (!copyStatus) return;
      copyStatus.textContent = message;
      copyStatus.classList.toggle("alert-success", success);
      copyStatus.classList.toggle("alert-error", !success);
      copyStatus.classList.remove("hidden");
    }

    function renderAccount() {
      if (welcomeEl) welcomeEl.textContent = account.username;
      if (avatarEl) avatarEl.textContent = (account.username || "A").slice(0, 1).toUpperCase();
      if (codeEl) codeEl.textContent = account.accessCode;
      if (previewBanner) previewBanner.classList.toggle("hidden", !account.isPreview);
      if (regenBtn) regenBtn.disabled = !account.token;
    }

    renderAccount();
    if (account.token) {
      authRequest("/auth/me", { token: account.token })
        .then((result) => {
          account = { ...account, ...result.user, accessCode: result.user.access_code };
          saveAccount(account);
          renderAccount();
        })
        .catch((error) => showDashboardMessage(error.message));
    }

    if (copyBtn) {
      copyBtn.addEventListener("click", async () => {
        if (!account.accessCode) return;
        try {
          await navigator.clipboard.writeText(account.accessCode);
          showDashboardMessage("Access code copied to clipboard.", true);
          setTimeout(() => copyStatus?.classList.add("hidden"), 2500);
        } catch {
          showDashboardMessage("Select and copy: " + account.accessCode);
        }
      });
    }

    if (regenBtn) {
      regenBtn.addEventListener("click", async () => {
        try {
          const result = await authRequest("/auth/access-code/regenerate", {
            method: "POST",
            token: account.token,
          });
          account = { ...account, accessCode: result.access_code };
          saveAccount(account);
          renderAccount();
          showDashboardMessage("Your offline access code was rotated.", true);
        } catch (error) {
          showDashboardMessage(error.message);
        }
      });
    }

    if (signOutBtn) {
      signOutBtn.addEventListener("click", async () => {
        if (account.token) {
          try {
            await authRequest("/auth/logout", { method: "POST", token: account.token });
          } catch (error) {
            console.warn("Airloom sign-out could not revoke the server token:", error);
          }
        }
        clearAccount();
        window.location.href = "../auth/sign-up/";
      });
    }
  }
})();
