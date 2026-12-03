const SEARCH_GROUP_PAGE_SIZE = 50;
let searchGroupLoadVersion = 0;
let sessionVersion = 0;
const groupChatLoads = new Map();

const state = {
    token: localStorage.getItem("pettrackerToken") || "",
    me: null,
    walkers: [],
    pets: [],
    petWalkDistancesByPetId: {},
    alerts: [],
    requests: [],
    dogWalks: [],
    searchGroups: [],
    searchGroupPage: 0,
    rejoinOptions: [],
    rejoinOptionsPage: 0,
    adminMetrics: null,
    selectedRequest: null,
    selectedWalk: null,
    map: null,
    mapLine: null,
    mapMarkers: []
};

const savedTheme = localStorage.getItem("pettrackerTheme") || "firuapp";
document.body.dataset.theme = savedTheme;

const el = {
    sessionStatus: document.getElementById("sessionStatus"),
    logoutBtn: document.getElementById("logoutBtn"),
    walkersWall: document.getElementById("walkersWall"),
    toast: document.getElementById("toast"),
    dashboardBand: document.getElementById("dashboardBand"),
    alertsPanel: document.getElementById("alertsPanel"),
    alertsList: document.getElementById("alertsList"),
    searchGroupsList: document.getElementById("searchGroupsList"),
    rejoinOptionsList: document.getElementById("rejoinOptionsList"),
    dashboardGreeting: document.getElementById("dashboardGreeting"),
    dashboardSubtitle: document.getElementById("dashboardSubtitle"),
    dashboardRole: document.getElementById("dashboardRole"),
    dashboardStats: document.getElementById("dashboardStats"),
    ownerPanel: document.getElementById("ownerPanel"),
    walkerPanel: document.getElementById("walkerPanel"),
    adminPanel: document.getElementById("adminPanel"),
    conversationPanel: document.getElementById("conversationPanel"),
    mapPanel: document.getElementById("mapPanel"),
    ownerRequests: document.getElementById("ownerRequests"),
    walkerRequests: document.getElementById("walkerRequests"),
    walkerDogWalks: document.getElementById("walkerDogWalks"),
    walkerProfileCard: document.getElementById("walkerProfileCard"),
    petsList: document.getElementById("petsList"),
    requestDetail: document.getElementById("requestDetail"),
    requestActions: document.getElementById("requestActions"),
    messagesList: document.getElementById("messagesList"),
    conversationTitle: document.getElementById("conversationTitle"),
    mapTitle: document.getElementById("mapTitle"),
    mapMeta: document.getElementById("mapMeta"),
    sendMyPositionBtn: document.getElementById("sendMyPositionBtn"),
    completeWalkBtn: document.getElementById("completeWalkBtn"),
    adminMetrics: document.getElementById("adminMetrics"),
    adminWalkers: document.getElementById("adminWalkers")
};

const themeToggleBtn = document.getElementById("themeToggleBtn");
themeToggleBtn.addEventListener("click", () => {
    const nextTheme = document.body.dataset.theme === "firuapp" ? "default" : "firuapp";
    document.body.dataset.theme = nextTheme;
    localStorage.setItem("pettrackerTheme", nextTheme);
    themeToggleBtn.setAttribute("aria-pressed", String(nextTheme === "firuapp"));
    themeToggleBtn.innerHTML = nextTheme === "firuapp"
        ? "<span aria-hidden=\"true\">◑</span> Vista clásica"
        : "<span aria-hidden=\"true\">◐</span> Vista FiruApp";
});

themeToggleBtn.setAttribute("aria-pressed", String(savedTheme === "firuapp"));
themeToggleBtn.innerHTML = savedTheme === "firuapp"
    ? "<span aria-hidden=\"true\">◑</span> Vista clásica"
    : "<span aria-hidden=\"true\">◐</span> Vista FiruApp";

document.getElementById("ownerRegisterForm").addEventListener("submit", registerOwner);
document.getElementById("loginForm").addEventListener("submit", login);
document.getElementById("resendVerificationForm").addEventListener("submit", resendVerificationEmail);
document.getElementById("walkerApplicationForm").addEventListener("submit", applyWalker);
document.getElementById("petForm").addEventListener("submit", createPet);
document.getElementById("searchGroupForm").addEventListener("submit", createSearchGroup);
document.getElementById("petShareForm").addEventListener("submit", sharePet);
document.getElementById("temporaryAccessForm").addEventListener("submit", createTemporaryAccess);
document.querySelector("#temporaryAccessForm select[name=petId]").addEventListener("change", loadTemporaryAccesses);
document.querySelector("#temporaryAccessForm [name=recurring]").addEventListener("change", updateTemporaryAccessFormState);
document.getElementById("temporaryAccessList").addEventListener("click", revokeTemporaryAccess);
document.getElementById("messageForm").addEventListener("submit", sendMessage);
document.getElementById("adminCreateWalkerForm").addEventListener("submit", createWalkerByAdmin);
document.getElementById("logoutBtn").addEventListener("click", logout);
document.getElementById("refreshWalkersBtn").addEventListener("click", loadPublicWalkers);
document.getElementById("refreshDashboardBtn").addEventListener("click", refreshDashboard);
document.getElementById("refreshAlertsBtn").addEventListener("click", refreshAlerts);
document.getElementById("refreshSearchGroupsBtn").addEventListener("click", refreshSearchGroups);
document.getElementById("refreshMapBtn").addEventListener("click", refreshSelectedWalkMap);
document.getElementById("sendMyPositionBtn").addEventListener("click", sendCurrentPosition);
document.getElementById("completeWalkBtn").addEventListener("click", completeSelectedWalk);
document.getElementById("alertsList").addEventListener("click", dismissAlert);
document.getElementById("searchGroupsPanel").addEventListener("click", handleSearchGroupClick);
document.getElementById("searchGroupsList").addEventListener("submit", handleSearchGroupForm);
document.getElementById("petsList").addEventListener("click", exportPetHistory);
document.querySelectorAll("[data-demo-email]").forEach((button) => {
    button.addEventListener("click", () => fillDemoLogin(button.dataset.demoEmail));
});

bootstrap();
setInterval(() => {
    if (state.token) {
        refreshInbox();
        refreshSelectedRequestMessages();
        refreshSelectedWalkMap();
        refreshAlerts();
    }
}, 15000);

async function bootstrap() {
    if (state.token) {
        try {
            if (await loadSession()) {
                await refreshDashboard();
                return;
            }
        } catch (error) {
            toast(error.message);
        }
    }
    renderSession();
    try {
        await loadPublicWalkers();
    } catch (error) {
        console.warn(error);
    }
}

async function api(path, { authenticated = true, ...options } = {}) {
    const headers = new Headers(options.headers || {});
    if (!headers.has("Accept")) {
        headers.set("Accept", "application/json");
    }
    if (!headers.has("Content-Type") && options.body && !(options.body instanceof FormData)) {
        headers.set("Content-Type", "application/json");
    }
    if (authenticated && state.token) {
        headers.set("Authorization", `Bearer ${state.token}`);
    }

    const response = await fetch(path, { ...options, headers });
    if (response.status === 204) {
        return null;
    }
    const text = await response.text();
    let data = null;
    try {
        data = text ? JSON.parse(text) : null;
    } catch {
        if (response.ok) throw new Error("El servidor devolvió una respuesta inesperada.");
    }
    if (!response.ok) {
        const message = data?.message || data?.error || `No se pudo completar la solicitud (${response.status}).`;
        throw Object.assign(new Error(message), { status: response.status });
    }
    return data;
}

function captureSession() {
    const version = sessionVersion;
    const token = state.token;
    return () => version === sessionVersion && token === state.token;
}

async function loadForSession(request, apply) {
    const isCurrentSession = captureSession();
    try {
        const data = await request(isCurrentSession);
        if (isCurrentSession()) await apply(data);
    } catch (error) {
        if (isCurrentSession()) throw error;
    }
}

function setToken(token) {
    if (state.token !== token) {
        clearSessionData();
    }
    state.token = token;
    localStorage.setItem("pettrackerToken", token);
}

function clearSessionData() {
    sessionVersion++;
    groupChatLoads.clear();
    state.me = null;
    state.pets = [];
    state.petWalkDistancesByPetId = {};
    state.alerts = [];
    state.searchGroups = [];
    state.searchGroupPage = 0;
    state.rejoinOptions = [];
    state.rejoinOptionsPage = 0;
    state.requests = [];
    state.dogWalks = [];
    state.myWalkerProfile = null;
    state.adminWalkers = [];
    state.adminMetrics = null;
    state.selectedRequest = null;
    state.selectedWalk = null;
    clearSessionPanels();
    renderSession();
    renderDashboard();
}

function clearSessionPanels() {
    [
        el.adminWalkers,
        el.adminMetrics,
        el.walkerProfileCard,
        el.ownerRequests,
        el.walkerRequests,
        el.walkerDogWalks,
        el.petsList,
        el.alertsList,
        el.searchGroupsList,
        el.rejoinOptionsList,
        el.requestDetail,
        el.requestActions,
        el.messagesList,
        el.mapMeta,
        document.getElementById("temporaryAccessList")
    ].forEach((container) => {
        container.innerHTML = "";
    });
    el.alertsPanel.hidden = true;
    el.conversationPanel.hidden = true;
    el.conversationTitle.textContent = "";
    document.getElementById("messageForm").reset();
    el.mapPanel.hidden = true;
    el.mapTitle.textContent = "";
    el.sendMyPositionBtn.hidden = true;
    el.completeWalkBtn.hidden = true;
    if (state.map) state.map.remove();
    state.map = null;
    state.mapLine = null;
    state.mapMarkers = [];
    renderSearchGroupPetOptions();
    renderPetShareOptions();
    renderTemporaryAccessPetOptions();
}

function logout() {
    state.token = "";
    clearSessionData();
    localStorage.removeItem("pettrackerToken");
    toast("Sesión cerrada.");
}

async function submitAuthForm(event, path, onSuccess) {
    event.preventDefault();
    const form = event.currentTarget;
    const submit = form.querySelector('button[type="submit"]');
    if (submit.disabled) return;
    submit.disabled = true;
    try {
        const response = await api(path, {
            method: "POST",
            authenticated: false,
            body: JSON.stringify(formToObject(form))
        });
        await onSuccess(response, form);
    } catch (error) {
        toast(error.message);
    } finally {
        submit.disabled = false;
    }
}

function registerOwner(event) {
    return submitAuthForm(event, "/api/auth/register", (response, form) => {
        form.reset();
        toast(response.message || "Cuenta creada. Revisa tu correo para confirmar la dirección antes de iniciar sesión.");
    });
}

function resendVerificationEmail(event) {
    return submitAuthForm(event, "/api/auth/resend-verification", (response) => toast(response.message));
}

function login(event) {
    return submitAuthForm(event, "/api/auth/login", async (response, form) => {
        if (typeof response?.token !== "string" || !response.token) {
            throw new Error("El servidor no devolvió un token de sesión.");
        }
        setToken(response.token);
        if (await loadSession()) {
            form.reset();
            toast("Sesión iniciada.");
            await refreshDashboard();
        }
    });
}

function fillDemoLogin(email) {
    const loginForm = document.getElementById("loginForm");
    loginForm.elements.email.value = email;
    loginForm.elements.password.value = "FiruDemo123!";
    loginForm.elements.email.focus();
    loginForm.scrollIntoView({ behavior: "smooth", block: "center" });
    toast("Credenciales demo cargadas. Pulsa Entrar.");
}

async function applyWalker(event) {
    event.preventDefault();
    const payload = normalizeNumbers(formToObject(event.currentTarget), ["experienceYears", "basePrice"]);
    await api("/api/walker-applications", {
        method: "POST",
        body: JSON.stringify(payload)
    });
    event.currentTarget.reset();
    toast("Postulación enviada. Un administrador debe aprobar tu perfil.");
    await loadPublicWalkers();
}

async function loadSession() {
    const isCurrentSession = captureSession();
    let user;
    try {
        user = await api("/api/me");
    } catch (error) {
        if (!isCurrentSession()) return false;
        if (error.status === 401 || error.status === 403) logout();
        throw error;
    }
    if (!isCurrentSession()) return false;
    state.me = user;
    renderSession();
    renderDashboard();
    return true;
}

async function refreshDashboard() {
    if (!state.token || !state.me) {
        return;
    }
    const isCurrentSession = captureSession();
    const loads = [
        loadPublicWalkers(),
        loadRequests(),
        loadDogWalks(),
        loadAlerts(),
        loadSearchGroups()
    ];

    if (state.me && state.me.role !== "WALKER") {
        loads.push(loadPets());
    }
    if (state.me && state.me.role === "WALKER") {
        loads.push(loadMyWalkerProfile());
    }
    if (state.me && state.me.role === "ADMIN") {
        loads.push(loadAdminWalkers());
        loads.push(loadAdminMetrics());
    }

    const results = await Promise.allSettled(loads);
    if (!isCurrentSession()) return;
    renderDashboard();
    if (results.some((result) => result.status === "rejected")) {
        toast("No se pudieron cargar algunos datos del panel.");
    }
    if (state.selectedRequest) {
        await selectRequest(state.selectedRequest.id);
    }
    if (isCurrentSession() && state.selectedWalk) {
        await selectDogWalk(state.selectedWalk.id);
    }
}

async function loadPublicWalkers() {
    state.walkers = await api("/api/public/walkers", { authenticated: false });
    renderWalkers();
}

async function loadAlerts() {
    await loadForSession(() => api("/api/alerts"), (alerts) => {
        state.alerts = alerts;
        renderAlerts();
    });
}

// REVIEWED
async function loadSearchGroups(groupPage = state.searchGroupPage, rejoinPage = state.rejoinOptionsPage) {
    const version = ++searchGroupLoadVersion;
    const isCurrentSession = captureSession();
    const pages = await Promise.all([
        loadSearchGroupPage("/api/search-groups", groupPage, isCurrentSession),
        loadSearchGroupPage("/api/search-groups/my/rejoin-options", rejoinPage, isCurrentSession)
    ]).catch((error) => {
        if (version === searchGroupLoadVersion && isCurrentSession()) throw error;
        return null;
    });
    if (!pages || version !== searchGroupLoadVersion || !isCurrentSession()) return;
    const [groups, rejoinOptions] = pages;
    state.searchGroups = groups.items;
    state.searchGroupPage = groups.page;
    state.rejoinOptions = rejoinOptions.items;
    state.rejoinOptionsPage = rejoinOptions.page;
    renderSearchGroups();
}

// REVIEWED
async function loadSearchGroupPage(path, page, isCurrentSession) {
    const items = await api(`${path}?page=${page}&size=${SEARCH_GROUP_PAGE_SIZE}`);
    if (!isCurrentSession() || items.length || page === 0) return { items, page };
    const previousPage = page - 1;
    return { items: await api(`${path}?page=${previousPage}&size=${SEARCH_GROUP_PAGE_SIZE}`), page: previousPage };
}

// REVIEWED
async function refreshSearchGroups() {
    if (!state.token || !state.me) {
        return;
    }
    const isCurrentSession = captureSession();
    try {
        await loadSearchGroups();
        if (isCurrentSession()) toast("Grupos de búsqueda actualizados.");
    } catch (error) {
        if (isCurrentSession()) toast(error.message);
    }
}

// REVIEWED
async function handleSearchGroupClick(event) {
    const isCurrentSession = captureSession();
    const pageButton = event.target.closest("[data-search-group-page]");
    if (pageButton) {
        pageButton.disabled = true;
        try {
            const page = Number(pageButton.dataset.searchGroupPage);
            if (pageButton.dataset.rejoinPage !== undefined) {
                await loadSearchGroups(state.searchGroupPage, page);
            } else {
                await loadSearchGroups(page);
            }
        } catch (error) {
            if (isCurrentSession()) toast(error.message);
        } finally {
            pageButton.disabled = false;
        }
        return;
    }

    const decisionButton = event.target.closest("[data-rejoin-request-action]");
    if (decisionButton) {
        const { groupId, requestId, rejoinRequestAction: action } = decisionButton.dataset;
        if (action === "reject" && !window.confirm("¿Rechazar esta solicitud de reingreso?")) return;
        decisionButton.disabled = true;
        try {
            await api(`/api/search-groups/${groupId}/rejoin-requests/${requestId}/${action}`, {
                method: "POST"
            });
            if (!isCurrentSession()) return;
            toast(action === "approve" ? "Solicitud aprobada. El miembro volvió al grupo." : "Solicitud rechazada.");
            await loadSearchGroups();
            if (isCurrentSession()) await loadPendingRejoinRequests(groupId);
        } catch (error) {
            decisionButton.disabled = false;
            if (isCurrentSession()) toast(error.message);
        }
        return;
    }

    const requestsButton = event.target.closest("[data-show-rejoin-requests]");
    if (requestsButton) {
        requestsButton.disabled = true;
        try {
            await loadPendingRejoinRequests(requestsButton.dataset.showRejoinRequests);
        } catch (error) {
            if (isCurrentSession()) toast(error.message);
        } finally {
            requestsButton.disabled = false;
        }
        return;
    }

    const button = event.target.closest("[data-group-action]");
    if (!button) return;
    const { groupId, groupAction } = button.dataset;
    button.disabled = true;
    try {
        const path = `/api/search-groups/${groupId}`;
        if (groupAction === "chat") {
            const page = button.dataset.messagePage;
            await loadGroupChat(groupId, page === undefined ? undefined : Number(page));
        } else if (groupAction === "roster") {
            await loadGroupRoster(groupId, Number(button.dataset.rosterPage || 0));
        } else {
            if (groupAction === "close"
                    && !window.confirm("¿Cerrar este grupo? Ya no se podrán unir voluntarios ni enviar mensajes.")) return;
            if (groupAction === "leave" && !window.confirm("¿Salir de este grupo?")) return;
            if (groupAction === "remove-member"
                    && !window.confirm("¿Retirar a este voluntario del grupo?")) return;
            const response = await applyGroupAction(path, groupAction, button.dataset.userId);
            if (!isCurrentSession()) return;
            toast(response?.message || {
                close: "Grupo cerrado. El historial se conserva.",
                reopen: "Grupo reabierto.",
                leave: "Saliste del grupo.",
                "remove-member": "Voluntario retirado.",
                join: "Solicitud procesada."
            }[groupAction]);
            await loadSearchGroups();
            if (isCurrentSession() && groupAction === "remove-member") await loadGroupRoster(groupId);
        }
    } catch (error) {
        if (isCurrentSession()) toast(error.message);
    } finally {
        button.disabled = false;
    }
}

// REVIEWED
async function applyGroupAction(path, action, userId) {
    if (action === "reopen") {
        return api(path, { method: "PUT", body: JSON.stringify({ status: "ACTIVE" }) });
    }
    if (action === "remove-member") {
        return api(`${path}/volunteers/${userId}`, { method: "DELETE" });
    }
    return api(`${path}/${action}`, { method: "POST" });
}

// REVIEWED
async function handleSearchGroupForm(event) {
    const form = event.target.closest("[data-group-form]");
    if (!form) return;
    event.preventDefault();
    const { groupId, groupForm } = form.dataset;
    const path = `/api/search-groups/${groupId}`;
    const submit = form.querySelector('button[type="submit"]');
    if (submit.disabled) return;
    const payload = formToObject(form);
    const isCurrentSession = captureSession();
    submit.disabled = true;
    try {
        if (groupForm === "message") {
            const savedMessage = await api(`${path}/messages`, { method: "POST", body: JSON.stringify(payload) });
            if (!isCurrentSession()) return;
            form.reset();
            toast("Mensaje enviado.");
            await loadGroupChat(groupId, undefined, savedMessage);
        } else if (groupForm === "member") {
            await api(`${path}/volunteers/${encodeURIComponent(payload.userId)}`, { method: "POST" });
            if (!isCurrentSession()) return;
            form.reset();
            toast("Voluntario agregado.");
            await loadSearchGroups();
            if (isCurrentSession()) await loadGroupRoster(groupId);
        } else if (groupForm === "candidates") {
            const candidates = await api(`${path}/member-candidates?q=${encodeURIComponent(payload.q)}`);
            if (!isCurrentSession()) return;
            const results = form.querySelector("[data-candidate-results]");
            results.replaceChildren(...candidates.map((user) => {
                const match = document.createElement("li");
                match.textContent = `#${user.id} · ${user.name} · ${user.email}`;
                return match;
            }));
            form.querySelector("[data-no-candidates]").hidden = candidates.length > 0;
        } else if (groupForm === "edit") {
            await api(path, { method: "PUT", body: JSON.stringify(payload) });
            if (!isCurrentSession()) return;
            toast("Grupo actualizado.");
            await loadSearchGroups();
        }
    } catch (error) {
        if (isCurrentSession()) toast(error.message);
    } finally {
        submit.disabled = false;
    }
}

// REVIEWED
async function loadGroupChat(groupId, page, savedMessage) {
    const selector = `[data-group-chat="${groupId}"]`;
    if (!el.searchGroupsList.querySelector(selector)) return;
    const load = {};
    groupChatLoads.set(groupId, load);
    const isCurrentSession = captureSession();
    const isCurrent = () => isCurrentSession() && groupChatLoads.get(groupId) === load;
    const path = `/api/search-groups/${groupId}/messages`;
    const latest = page === undefined;
    let history;
    try {
        history = latest
            ? await api(`${path}/latest?size=${SEARCH_GROUP_PAGE_SIZE}`)
            : { page, messages: await api(`${path}?page=${page}&size=${SEARCH_GROUP_PAGE_SIZE}`) };
        if (!isCurrent()) return;
    } catch (error) {
        if (isCurrent()) throw error;
        return;
    } finally {
        if (groupChatLoads.get(groupId) === load) groupChatLoads.delete(groupId);
    }
    const container = el.searchGroupsList.querySelector(selector);
    if (!container) return;
    const { messages } = history;
    const savedOutsidePage = savedMessage && !messages.some((message) => message.id === savedMessage.id);
    const group = state.searchGroups.find((entry) => String(entry.id) === groupId);
    container.innerHTML = `
        ${savedOutsidePage ? `<p class="muted">Tu mensaje enviado</p>${renderGroupMessage(savedMessage)}` : ""}
        <div class="list-stack">
            ${messages.map(renderGroupMessage).join("") || '<p class="muted">No hay mensajes en esta página.</p>'}
        </div>
        ${renderGroupPagination(history.page, !latest && messages.length === SEARCH_GROUP_PAGE_SIZE,
            `data-group-id="${groupId}" data-group-action="chat" data-message-page`)}
        ${isActiveSearchGroup(group) ? `<form class="stack-form compact" data-group-form="message" data-group-id="${groupId}">
            <textarea name="body" aria-label="Mensaje" maxlength="2000" required></textarea>
            <button type="submit">Enviar mensaje</button>
        </form>` : ""}
    `;
}

// REVIEWED
function renderGroupMessage(message) {
    return `<article class="list-item">
        <strong>${escapeHtml(message.senderName || "Voluntario")}</strong>
        <small>${escapeHtml(formatDateTime(message.createdAt))}</small>
        <p>${escapeHtml(message.body)}</p>
    </article>`;
}

// REVIEWED
async function loadGroupRoster(groupId, page = 0) {
    const group = state.searchGroups.find((entry) => String(entry.id) === groupId);
    const container = el.searchGroupsList.querySelector(`[data-group-roster="${groupId}"]`);
    if (!container || !group?.canViewRoster) return;
    await loadForSession(() => api(`/api/search-groups/${groupId}/volunteers?page=${page}&size=${SEARCH_GROUP_PAGE_SIZE}`), (members) => {
        container.innerHTML = `
        <div class="list-stack">
            ${members.map((member) => `<article class="list-item">
                <strong>${escapeHtml(member.userName || "Voluntario")} · #${member.userId}</strong>
                ${group.canManageMembers && !(group.canClose && member.userId === state.me?.id)
                        && member.userId !== group.createdById
                    ? `<button type="button" class="ghost-button" data-group-id="${groupId}"
                        data-group-action="remove-member" data-user-id="${member.userId}">Retirar</button>`
                    : ""}
            </article>`).join("") || '<p class="muted">No hay voluntarios en esta página.</p>'}
        </div>
        ${renderGroupPagination(page, members.length === SEARCH_GROUP_PAGE_SIZE,
            `data-group-id="${groupId}" data-group-action="roster" data-roster-page`)}
        `;
    });
}

// REVIEWED
async function loadPendingRejoinRequests(groupId) {
    await loadForSession(() => api(`/api/search-groups/${groupId}/rejoin-requests`), (requests) => {
        renderPendingRejoinRequests(groupId, requests);
    });
}

function renderPendingRejoinRequests(groupId, requests) {
    const container = el.searchGroupsList.querySelector(`[data-rejoin-request-list="${groupId}"]`);
    if (!container) return;
    const group = state.searchGroups.find((entry) => String(entry.id) === groupId);
    container.innerHTML = requests.length
        ? requests.map((request) => `
            <article class="list-item">
                <strong>${escapeHtml(request.volunteerName || "Voluntario")}</strong>
                <p>Solicita volver al grupo · ${escapeHtml(formatDateTime(request.createdAt))}</p>
                ${isActiveSearchGroup(group)
                    ? `<button type="button" class="icon-button" data-group-id="${groupId}"
                        data-request-id="${request.id}" data-rejoin-request-action="approve">Aprobar</button>`
                    : ""}
                <button type="button" class="ghost-button" data-group-id="${groupId}"
                    data-request-id="${request.id}" data-rejoin-request-action="reject">Rechazar</button>
            </article>
        `).join("")
        : `<p class="muted">No hay solicitudes de reingreso pendientes.</p>`;
}

async function refreshAlerts() {
    if (!state.token || !state.me) {
        return;
    }
    try {
        await loadAlerts();
    } catch (error) {
        console.warn(error);
    }
}

// REVIEWED
async function refreshInbox() {
    if (!state.token || !state.me) {
        return;
    }
    const isCurrentSession = captureSession();
    try {
        await Promise.all([loadRequests(), loadDogWalks()]);
        if (isCurrentSession() && state.me) renderInbox();
    } catch (error) {
        if (isCurrentSession()) console.warn(error);
    }
}

async function dismissAlert(event) {
    const button = event.target.closest("[data-dismiss-alert]");
    if (!button) {
        return;
    }

    const isCurrentSession = captureSession();
    button.disabled = true;
    try {
        await api(`/api/alerts/${button.dataset.dismissAlert}`, { method: "DELETE" });
        if (!isCurrentSession()) return;
        state.alerts = state.alerts.filter((alert) => String(alert.id) !== button.dataset.dismissAlert);
        renderAlerts();
    } catch (error) {
        button.disabled = false;
        if (isCurrentSession()) toast(error.message);
    }
}

async function loadPets() {
    await loadForSession(async (isCurrentSession) => {
        const pets = await api("/api/pets");
        if (!isCurrentSession()) return;
        const walkDistances = await fetchPetWalkDistances(pets, isCurrentSession);
        return { pets, walkDistances };
    }, ({ pets, walkDistances }) => {
        state.pets = pets;
        state.petWalkDistancesByPetId = walkDistances;
        renderSearchGroupPetOptions();
        renderPetShareOptions();
        renderTemporaryAccessPetOptions();
        updateTemporaryAccessFormState();
    });
}

async function createTemporaryAccess(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const payload = formToObject(form);
    const recurring = form.querySelector('[name="recurring"]').checked;
    const body = {
        email: payload.email,
        startsAt: new Date(payload.startsAt).toISOString(),
        expiresAt: new Date(payload.expiresAt).toISOString(),
        recurring,
        recurringDays: [...form.querySelectorAll('[name="recurringDays"]:checked')].map((input) => input.value),
        recurringStartTime: payload.recurringStartTime || null,
        recurringEndTime: payload.recurringEndTime || null,
        canViewLocation: form.querySelector('[name="canViewLocation"]').checked,
        canViewAlerts: form.querySelector('[name="canViewAlerts"]').checked,
        canViewHistory: form.querySelector('[name="canViewHistory"]').checked
    };
    try {
        await api(`/api/pets/${payload.petId}/temporary-access`, { method: "POST", body: JSON.stringify(body) });
        form.querySelector('[name="email"]').value = "";
        document.getElementById("temporaryAccessMessage").textContent = "Acceso creado y correo enviado.";
        toast("Acceso temporal enviado por correo.");
        await loadTemporaryAccesses();
    } catch (error) {
        toast(error.message);
    }
}

async function loadTemporaryAccesses() {
    const petId = document.querySelector("#temporaryAccessForm select[name=petId]").value;
    const list = document.getElementById("temporaryAccessList");
    if (!petId) {
        list.innerHTML = "";
        return;
    }
    const isCurrentSession = captureSession();
    try {
        const accesses = await api(`/api/pets/${petId}/temporary-access`);
        if (!isCurrentSession()) return;
        list.innerHTML = accesses.length ? accesses.map((access) => `
            <article class="list-item compact-item">
                <strong>${escapeHtml(access.userEmail || access.userName || "Usuario")}</strong>
                <div class="meta-line"><span>${formatDateTime(access.startsAt)} → ${formatDateTime(access.expiresAt)}</span><span>${access.currentlyActive ? "Activo ahora" : access.active ? "Programado" : "Revocado"}</span></div>
                <button type="button" class="icon-button" data-revoke-temporary-access="${access.id}" ${access.active ? "" : "disabled"}>Revocar</button>
            </article>`).join("") : `<div class="empty-state compact-empty">No hay accesos temporales para esta mascota.</div>`;
    } catch (error) {
        if (!isCurrentSession()) return;
        list.innerHTML = `<div class="empty-state compact-empty">${escapeHtml(error.message)}</div>`;
    }
}

async function revokeTemporaryAccess(event) {
    const button = event.target.closest("[data-revoke-temporary-access]");
    if (!button) return;
    const petId = document.querySelector("#temporaryAccessForm select[name=petId]").value;
    button.disabled = true;
    try {
        await api(`/api/pets/${petId}/temporary-access/${button.dataset.revokeTemporaryAccess}`, { method: "DELETE" });
        toast("Acceso temporal revocado.");
        await loadTemporaryAccesses();
    } catch (error) {
        button.disabled = false;
        toast(error.message);
    }
}

async function sharePet(event) {
    event.preventDefault();
    const payload = formToObject(event.currentTarget);
    try {
        await api(`/api/pets/${payload.petId}/shares`, {
            method: "POST",
            body: JSON.stringify({ email: payload.email })
        });
        event.currentTarget.reset();
        toast("Acceso compartido con la persona autorizada.");
    } catch (error) {
        toast(error.message);
    }
}

async function createSearchGroup(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const submit = form.querySelector('button[type="submit"]');
    if (submit.disabled) return;
    const payload = formToObject(form);
    payload.petId = Number(payload.petId);
    submit.disabled = true;
    try {
        await api("/api/search-groups", { method: "POST", body: JSON.stringify(payload) });
        form.reset();
        toast(payload.visibility === "PUBLIC" ? "Grupo público creado: cualquiera puede verlo y unirse." : "Grupo privado creado.");
        try {
            await loadSearchGroups(0);
        } catch (error) {
            toast("Grupo creado. No se pudo actualizar la lista.");
        }
    } catch (error) {
        toast(error.message);
    } finally {
        submit.disabled = false;
    }
}

function renderSearchGroupPetOptions() {
    const select = document.querySelector("#searchGroupForm select[name=petId]");
    if (!select) return;
    const current = select.value;
    select.innerHTML = `<option value="">Selecciona la mascota perdida</option>` + state.pets
        .map((pet) => `<option value="${pet.id}">${escapeHtml(pet.name)} · #${pet.id}</option>`)
        .join("");
    select.value = current;
}

function renderPetShareOptions() {
    const select = document.querySelector("#petShareForm select[name=petId]");
    if (!select) return;
    const current = select.value;
    select.innerHTML = `<option value="">Selecciona la mascota</option>` + state.pets
        .map((pet) => `<option value="${pet.id}">${escapeHtml(pet.name)} · #${pet.id}</option>`)
        .join("");
    select.value = current;
}

function renderTemporaryAccessPetOptions() {
    const select = document.querySelector("#temporaryAccessForm select[name=petId]");
    if (!select) return;
    const current = select.value;
    select.innerHTML = `<option value="">Selecciona la mascota</option>` + state.pets
        .map((pet) => `<option value="${pet.id}">${escapeHtml(pet.name)} · #${pet.id}</option>`)
        .join("");
    select.value = current;
}

function updateTemporaryAccessFormState() {
    const form = document.getElementById("temporaryAccessForm");
    if (!form || !state.me) return;
    const plan = state.me.plan || "BASIC";
    const basic = plan === "BASIC" && state.me.role !== "ADMIN";
    const recurring = form.querySelector('[name="recurring"]');
    form.querySelectorAll("input, select, button").forEach((input) => {
        if (input.dataset.revokeTemporaryAccess) return;
        input.disabled = basic;
    });
    recurring.disabled = basic || plan !== "PREMIUM";
    form.querySelector(".temporary-recurring-fields").hidden = !recurring.checked || recurring.disabled;
    form.querySelector("#temporaryAccessMessage").textContent = basic
        ? "Disponible desde el plan Family."
        : plan === "PREMIUM" ? "Premium permite horarios recurrentes." : "Family permite accesos con fecha de inicio y vencimiento.";
}

async function exportPetHistory(event) {
    const button = event.target.closest("[data-export-pet-history]");
    if (!button) return;
    const isCurrentSession = captureSession();
    button.disabled = true;
    try {
        const format = button.dataset.exportFormat || "pdf";
        const response = await fetch(`/api/pets/${button.dataset.exportPetHistory}/history/export?format=${format}`, {
            headers: { Authorization: `Bearer ${state.token}` }
        });
        if (!response.ok) {
            const data = await response.json().catch(() => null);
            throw new Error(data?.message || "La descarga de reportes es exclusiva de Premium.");
        }
        const blob = await response.blob();
        if (!isCurrentSession()) return;
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = `pettracker-route-report.${format}`;
        link.click();
        URL.revokeObjectURL(url);
    } catch (error) {
        if (isCurrentSession()) toast(error.message);
    } finally {
        button.disabled = false;
    }
}

async function fetchPetWalkDistances(pets, isCurrentSession) {
    const entries = await Promise.all(pets.map(async (pet) => {
        try {
            const distances = await api(`/api/pets/${pet.id}/walk-distance/week`);
            return [pet.id, distances];
        } catch (error) {
            if (isCurrentSession()) console.warn(error);
            return [pet.id, []];
        }
    }));
    return Object.fromEntries(entries);
}

async function loadRequests() {
    await loadForSession(() => api("/api/walk-requests"), (requests) => { state.requests = requests; });
}

async function loadDogWalks() {
    await loadForSession(() => api("/api/dog-walks"), (walks) => { state.dogWalks = walks; });
}

async function loadMyWalkerProfile() {
    await loadForSession(() => api("/api/walkers/me"), (profile) => { state.myWalkerProfile = profile; });
}

async function loadAdminWalkers() {
    await loadForSession(() => api("/api/admin/walkers"), (walkers) => { state.adminWalkers = walkers; });
}

async function loadAdminMetrics() {
    await loadForSession(() => api("/api/admin/metrics"), (metrics) => { state.adminMetrics = metrics; });
}

function renderSession() {
    if (!state.me) {
        el.sessionStatus.textContent = "No has iniciado sesión.";
        el.logoutBtn.hidden = true;
        return;
    }
    el.sessionStatus.innerHTML = `
        <strong>${escapeHtml(state.me.name)}</strong><br>
        ${escapeHtml(state.me.email)}<br>
        Rol: ${state.me.role}
    `;
    el.logoutBtn.hidden = false;
}

function renderWalkers() {
    if (!state.walkers.length) {
        el.walkersWall.innerHTML = `<div class="empty-state">No hay paseadores aprobados todavía.</div>`;
        return;
    }

    el.walkersWall.innerHTML = state.walkers.map((walker) => `
        <article class="walker-card">
            <header>
                <div>
                    <strong>${escapeHtml(walker.name)}</strong>
                    <div class="muted">${escapeHtml(walker.neighborhood || "Zona sin definir")}</div>
                </div>
                <span class="tag ok">$${formatMoney(walker.basePrice)} base</span>
            </header>
            <div>${escapeHtml(walker.bio || "Sin biografía")}</div>
            <div class="tag-row">
                <span class="tag">${escapeHtml((walker.experienceYears ?? 0) + " años")}</span>
                <span class="tag">${escapeHtml(walker.services || "Paseos")}</span>
                <span class="tag">${escapeHtml(walker.availability || "Disponibilidad por acordar")}</span>
            </div>
            <div class="muted">${escapeHtml(walker.priceNotes || "Tarifa final a convenir por chat.")}</div>
            ${renderRequestFormForWalker(walker)}
        </article>
    `).join("");

    el.walkersWall.querySelectorAll("form[data-walker-form]").forEach((form) => {
        form.addEventListener("submit", submitWalkRequest);
    });
}

function renderRequestFormForWalker(walker) {
    if (!state.me || (state.me.role !== "USER" && state.me.role !== "ADMIN")) {
        return `<div class="empty-state">Inicia sesión como dueño para solicitar un paseo o abrir el chat.</div>`;
    }

    const petOptions = state.pets.length
        ? state.pets.map((pet) => `<option value="${pet.id}">${escapeHtml(pet.name)} (${escapeHtml(pet.type)})</option>`).join("")
        : `<option value="">Sin mascotas registradas</option>`;

    return `
        <form class="stack-form compact" data-walker-form="${walker.id}">
            <select name="petId">${petOptions}</select>
            <input name="requestedStart" type="datetime-local">
            <input name="durationMinutes" type="number" min="15" step="15" placeholder="Duración en minutos">
            <input name="ownerBudget" type="number" min="0" step="0.01" placeholder="Presupuesto propuesto">
            <input name="serviceAddress" placeholder="Dirección o punto de encuentro">
            <textarea name="notes" rows="3" placeholder="Mensaje inicial para convenir detalles"></textarea>
            <button type="submit">Solicitar paseo / abrir chat</button>
        </form>
    `;
}

async function submitWalkRequest(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const walkerProfileId = Number(form.dataset.walkerForm);
    const payload = normalizeNumbers(formToObject(form), ["petId", "durationMinutes", "ownerBudget"]);
    payload.walkerProfileId = walkerProfileId;
    if (!payload.petId) {
        delete payload.petId;
    }
    const isCurrentSession = captureSession();
    await loadForSession(() => api("/api/walk-requests", {
        method: "POST",
        body: JSON.stringify(payload)
    }), async (request) => {
        form.reset();
        toast("Solicitud enviada. Ya puedes seguir la conversación.");
        await refreshDashboard();
        if (isCurrentSession()) await selectRequest(request.id);
    });
}

async function createPet(event) {
    event.preventDefault();
    const payload = normalizeNumbers(formToObject(event.currentTarget), ["age", "weight"]);
    await api("/api/pets", {
        method: "POST",
        body: JSON.stringify(payload)
    });
    event.currentTarget.reset();
    toast("Mascota registrada.");
    await refreshDashboard();
}

function renderDashboard() {
    const loggedIn = Boolean(state.me);
    el.dashboardBand.hidden = !loggedIn;
    if (!loggedIn) {
        el.dashboardStats.innerHTML = "";
        renderWalkers();
        return;
    }

    const isWalker = state.me.role === "WALKER";
    const isAdmin = state.me.role === "ADMIN";
    const roleLabel = isWalker ? "Paseador" : isAdmin ? "Administrador" : "Dueño";
    el.dashboardGreeting.textContent = `Hola, ${state.me.name}`;
    el.dashboardSubtitle.textContent = isWalker
        ? "Revisa solicitudes nuevas, responde a cada familia y comienza el paseo cuando esté confirmado."
        : "Revisa el estado de tus mascotas y encuentra un paseador disponible para tu próximo paseo.";
    const planLabel = state.me.plan ? String(state.me.plan).replace("_", " ") : "BASIC";
    el.dashboardRole.textContent = `${roleLabel} · ${planLabel}`;
    renderInbox();
    el.ownerPanel.hidden = isWalker;
    el.walkerPanel.hidden = !isWalker;
    el.adminPanel.hidden = !isAdmin;

    if (!isWalker) {
        renderPets();
    }
    if (isWalker) {
        renderWalkerProfile();
    }
    if (isAdmin) {
        renderAdminMetrics();
        renderAdminWalkers();
    }
    renderAlerts();
    renderSearchGroups();
    renderWalkers();
}

// REVIEWED
function renderInbox() {
    const isWalker = state.me.role === "WALKER";
    renderDashboardStats(isWalker, state.me.role === "ADMIN");
    if (isWalker) {
        renderRequestList(el.walkerRequests, state.requests, "Aquí verás las solicitudes que te enviaron.");
        renderDogWalkList();
    } else {
        renderRequestList(el.ownerRequests, state.requests, "Selecciona una solicitud para conversar, aceptar o ver el paseo.");
    }
}

function renderDashboardStats(isWalker, isAdmin) {
    const pendingRequests = state.requests.filter((request) => request.status === "PENDING").length;
    const activeRequests = state.requests.filter((request) => ["ACCEPTED", "IN_PROGRESS"].includes(request.status)).length;
    const activeWalks = state.dogWalks.filter((walk) => walk.status === "IN_PROGRESS").length;
    const stats = isWalker
        ? [
            ["Solicitudes nuevas", pendingRequests, "Por revisar"],
            ["En negociación", state.requests.filter((request) => request.status === "NEGOTIATING").length, "Conversaciones abiertas"],
            ["Paseos activos", activeWalks, "Seguimiento en mapa"]
        ]
        : isAdmin
            ? [
                ["Paseadores visibles", state.walkers.length, "Perfiles disponibles"],
                ["Solicitudes", state.requests.length, "Todas las cuentas"],
                ["Paseos activos", activeWalks, "En seguimiento"]
            ]
            : [
                ["Mis mascotas", state.pets.length, "Registradas en FiruApp"],
                ["Solicitudes", state.requests.length, `${activeRequests} activas`],
                ["Paseos activos", activeWalks, "Seguimiento en mapa"]
            ];

    el.dashboardStats.innerHTML = stats.map(([label, value, detail], index) => `
        <article class="dashboard-stat dashboard-stat-${index + 1}">
            <span class="stat-icon" aria-hidden="true">${["✦", "⌁", "◉"][index]}</span>
            <div><strong>${formatNumber(value)}</strong><span>${label}</span><small>${detail}</small></div>
        </article>
    `).join("");
}

function renderAlerts() {
    if (!el.alertsPanel || !el.alertsList) {
        return;
    }
    if (!state.me || !state.alerts.length) {
        el.alertsPanel.hidden = true;
        el.alertsList.innerHTML = "";
        return;
    }

    el.alertsPanel.hidden = false;
    el.alertsList.innerHTML = state.alerts.map((alert) => `
        <article class="alert-item">
            <div class="alert-item-main">
                <header>
                    <strong>${escapeHtml(alert.petName || "Mascota")}</strong>
                    <span class="tag warn">${escapeHtml(alert.alertType || "ALERTA")}</span>
                </header>
                <p>${escapeHtml(alert.metadata || "Alerta de geocerca")}</p>
                <small>${escapeHtml(formatDateTime(alert.createdAt))}</small>
            </div>
            <button type="button" class="icon-button" data-dismiss-alert="${alert.id}">Ocultar</button>
        </article>
    `).join("");
}

// REVIEWED
function renderSearchGroups() {
    if (!el.searchGroupsList) {
        return;
    }
    if (!state.me) {
        el.searchGroupsList.innerHTML = `<div class="empty-state">Inicia sesión para ver y apoyar grupos de búsqueda.</div>`;
        el.rejoinOptionsList.innerHTML = "";
        return;
    }

    const cards = state.searchGroups.map((group) => `
        <article class="list-item search-group-card">
            <header>
                <div>
                    <strong>${escapeHtml(group.groupName || "Grupo de búsqueda")}</strong>
                    <div class="muted">${escapeHtml(group.petName || "Mascota sin nombre")}</div>
                </div>
                <span class="tag ${isActiveSearchGroup(group) ? "ok" : "warn"}">
                    ${escapeHtml(group.status || "Sin estado")}
                </span>
            </header>
            <span class="tag ${group.visibility === "PUBLIC" ? "ok" : "muted"}">
                ${group.visibility === "PUBLIC" ? "Público · cualquiera puede unirse" : "Privado"}
            </span>
            <p>${escapeHtml(group.description || "Espacio para coordinar las actividades de este grupo.")}</p>
            <div class="meta-line">
                <span>${escapeHtml([group.area, group.city].filter(Boolean).join(" · ") || "Zona sin definir")}</span>
                <span>${formatNumber(group.membersCount || 0)} voluntario(s)</span>
            </div>
            ${!isActiveSearchGroup(group) ? '<p class="muted">Grupo cerrado.</p>' : ""}
            <div class="meta-line">
                ${isActiveSearchGroup(group) && !group.activeMember && !group.revokedMember
                    && (group.visibility === "PUBLIC" || group.canManageMembers)
                    ? groupActionButton(group.id, "join", "Unirme al grupo") : ""}
                ${group.activeMember && !group.canClose
                    ? groupActionButton(group.id, "leave", "Salir del grupo") : ""}
                ${group.canClose ? (isActiveSearchGroup(group)
                    ? groupActionButton(group.id, "close", "Cerrar grupo")
                    : groupActionButton(group.id, "reopen", "Reabrir grupo")) : ""}
                ${group.activeMember || group.canManageMembers
                    ? groupActionButton(group.id, "chat", isActiveSearchGroup(group) ? "Ver chat" : "Ver historial") : ""}
                ${group.canViewRoster ? groupActionButton(group.id, "roster", "Ver voluntarios") : ""}
                ${group.canClose
                    ? `<button type="button" class="icon-button" data-show-rejoin-requests="${group.id}">Solicitudes de reingreso</button>`
                    : ""}
            </div>
            ${group.activeMember || group.canManageMembers ? `<div data-group-chat="${group.id}"></div>` : ""}
            ${group.canViewRoster ? `<div data-group-roster="${group.id}"></div>` : ""}
            ${group.canClose
                ? `<div data-rejoin-request-list="${group.id}"></div>` : ""}
            ${group.canManageMembers ? renderGroupManagement(group) : ""}
        </article>
    `).join("");
    el.searchGroupsList.innerHTML = (cards || '<div class="empty-state">No hay grupos de búsqueda visibles.</div>')
        + renderGroupPagination(state.searchGroupPage, state.searchGroups.length === SEARCH_GROUP_PAGE_SIZE,
            "data-search-group-page");

    const options = state.rejoinOptions.map(({ groupId, groupName, pendingRequestId }) => `
        <article class="list-item">
            <strong>${escapeHtml(groupName)}</strong>
            ${pendingRequestId
                ? '<span class="muted">Solicitud pendiente de revisión.</span>'
                : groupActionButton(groupId, "join", "Solicitar reingreso")}
        </article>
    `).join("");
    el.rejoinOptionsList.innerHTML = (options || state.rejoinOptionsPage > 0)
        ? '<h4>Reingreso a grupos</h4>' + options
            + renderGroupPagination(state.rejoinOptionsPage, state.rejoinOptions.length === SEARCH_GROUP_PAGE_SIZE,
                "data-rejoin-page data-search-group-page")
        : "";
}

// REVIEWED
function isActiveSearchGroup(group) {
    return group?.status?.toUpperCase() === "ACTIVE";
}

// REVIEWED
function groupActionButton(groupId, action, label) {
    return `<button type="button" class="icon-button" data-group-action="${action}" data-group-id="${groupId}">${label}</button>`;
}

// REVIEWED
function renderGroupPagination(page, hasNext, pageAttribute) {
    if (!page && !hasNext) return "";
    return `<div class="meta-line">
        ${page > 0 ? `<button type="button" class="ghost-button" ${pageAttribute}="${page - 1}">Anterior</button>` : ""}
        ${hasNext ? `<button type="button" class="ghost-button" ${pageAttribute}="${page + 1}">Siguiente</button>` : ""}
    </div>`;
}

// REVIEWED
function renderGroupManagement(group) {
    return `
        <details>
            <summary>Editar grupo</summary>
            <form class="stack-form compact" data-group-form="edit" data-group-id="${group.id}">
                <label>Nombre <input name="groupName" maxlength="255" value="${escapeHtml(group.groupName || "")}" required></label>
                <label>Visibilidad <select name="visibility">
                    <option value="PRIVATE" ${group.visibility === "PRIVATE" ? "selected" : ""}>Privado</option>
                    <option value="PUBLIC" ${group.visibility === "PUBLIC" ? "selected" : ""}>Público</option>
                </select></label>
                <label>Descripción <textarea name="description" maxlength="1000">${escapeHtml(group.description || "")}</textarea></label>
                <label>Zona <input name="area" maxlength="255" value="${escapeHtml(group.area || "")}"></label>
                <label>Ciudad <input name="city" maxlength="255" value="${escapeHtml(group.city || "")}"></label>
                <button type="submit">Guardar cambios</button>
            </form>
        </details>
        ${isActiveSearchGroup(group) ? `<details>
            <summary>Agregar voluntarios</summary>
            ${state.me.role === "ADMIN" ? `<form class="stack-form compact" data-group-form="candidates" data-group-id="${group.id}">
                <label>Nombre o correo <input type="search" name="q" minlength="2" maxlength="100" required></label>
                <button type="submit">Buscar candidatos</button>
                <ul data-candidate-results></ul>
                <p data-no-candidates hidden>No se encontraron candidatos.</p>
            </form>` : ""}
            <form class="stack-form compact" data-group-form="member" data-group-id="${group.id}">
                <label>ID de usuario <input name="userId" inputmode="numeric" pattern="[1-9][0-9]*" required></label>
                <button type="submit">Agregar voluntario</button>
            </form>
        </details>` : ""}
    `;
}

function renderPets() {
    if (!state.pets.length) {
        el.petsList.innerHTML = `<div class="empty-state">No tienes mascotas registradas.</div>`;
        return;
    }
    el.petsList.innerHTML = state.pets.map((pet) => `
        <article class="list-item">
            <header>
                <strong>${escapeHtml(pet.name)}</strong>
                <span class="tag ${pet.status === "ACTIVE" ? "ok" : "warn"}">${escapeHtml(pet.statusLabel || pet.status)}</span>
            </header>
            <div class="meta-line">
                <span>${escapeHtml(pet.type || "Sin tipo")}</span>
                <span>${escapeHtml(pet.race || "Sin raza")}</span>
                <span>${escapeHtml(pet.neighborhood || "Ubicación sin resolver")}</span>
            </div>
            ${state.me?.plan === "PREMIUM" || state.me?.role === "ADMIN"
                ? `<div class="pet-report-actions">
                    <button type="button" class="icon-button" data-export-pet-history="${pet.id}" data-export-format="pdf">Descargar PDF</button>
                    <button type="button" class="icon-button" data-export-pet-history="${pet.id}" data-export-format="csv">Descargar CSV</button>
                </div>`
                : `<button type="button" class="icon-button" data-export-pet-history="${pet.id}" data-export-format="pdf">Reporte · solo Premium</button>`}
            ${renderPetWeeklyDistanceTable(pet)}
        </article>
    `).join("");
}

function renderPetWeeklyDistanceTable(pet) {
    const distances = state.petWalkDistancesByPetId[pet.id] || [];
    if (!distances.length) {
        return `<div class="empty-state compact-empty">Sin datos de caminata esta semana.</div>`;
    }

    const totalKm = distances.reduce((total, day) => total + Number(day.distanceKm || 0), 0);
    return `
        <div class="mini-table-wrap">
            <div class="mini-table-title">
                <strong>Km caminados esta semana</strong>
                <span>${formatKm(totalKm)} km</span>
            </div>
            <table class="mini-table">
                <thead>
                    <tr>
                        <th>Día</th>
                        <th>Fecha</th>
                        <th>Km</th>
                    </tr>
                </thead>
                <tbody>
                    ${distances.map((day) => `
                        <tr>
                            <td>${formatWeekday(day.dayOfWeek)}</td>
                            <td>${formatDate(day.date)}</td>
                            <td>${formatKm(day.distanceKm)}</td>
                        </tr>
                    `).join("")}
                </tbody>
            </table>
        </div>
    `;
}

function renderWalkerProfile() {
    if (!state.myWalkerProfile) {
        el.walkerProfileCard.innerHTML = `<div class="empty-state">No existe perfil de paseador vinculado a tu usuario.</div>`;
        return;
    }
    const walker = state.myWalkerProfile;
    el.walkerProfileCard.innerHTML = `
        <article class="list-item">
            <header>
                <strong>${escapeHtml(walker.name)}</strong>
                <span class="tag ${walker.approvalStatus === "APPROVED" ? "ok" : "warn"}">${walker.approvalStatus}</span>
            </header>
            <div>${escapeHtml(walker.bio || "Sin biografía")}</div>
            <div class="meta-line">
                <span>Zona: ${escapeHtml(walker.neighborhood || "Sin zona")}</span>
                <span>Tarifa base: $${formatMoney(walker.basePrice)}</span>
            </div>
            <div class="muted">${escapeHtml(walker.priceNotes || "Sin notas de tarifa")}</div>
        </article>
    `;
}

function renderRequestList(container, requests, emptyText) {
    if (!requests.length) {
        container.innerHTML = `<div class="empty-state">${emptyText}</div>`;
        return;
    }
    container.innerHTML = requests.map((request) => `
        <article class="list-item request-card ${request.status === "PENDING" ? "request-card-new" : ""}">
            <header>
                <div>
                    <strong>${escapeHtml(request.petName || "Paseo sin mascota asignada")}</strong>
                    <div class="muted">${escapeHtml(state.me.role === "WALKER" ? request.ownerName : request.walkerName)}</div>
                </div>
                <span class="tag ${request.status === "ACCEPTED" || request.status === "IN_PROGRESS" || request.status === "COMPLETED" ? "ok" : "warn"}">${formatRequestStatus(request.status)}</span>
            </header>
            <div class="meta-line">
                <span>${formatDateTime(request.requestedStart)}</span>
                <span>${request.durationMinutes ? request.durationMinutes + " min" : "Duración por definir"}</span>
                <span>Dueño $${formatMoney(request.ownerBudget)}</span>
                <span>Paseador $${formatMoney(request.walkerQuotedPrice)}</span>
            </div>
            ${request.notes ? `<p class="request-note">“${escapeHtml(request.notes)}”</p>` : ""}
            <button data-request-id="${request.id}" class="icon-button">${state.me.role === "WALKER" ? "Revisar solicitud" : "Abrir detalle"}</button>
        </article>
    `).join("");

    container.querySelectorAll("[data-request-id]").forEach((button) => {
        button.addEventListener("click", async () => {
            await selectRequest(Number(button.dataset.requestId));
        });
    });
}

function renderDogWalkList() {
    if (!state.dogWalks.length) {
        el.walkerDogWalks.innerHTML = `<div class="empty-state">Todavía no hay paseos iniciados.</div>`;
        return;
    }
    el.walkerDogWalks.innerHTML = state.dogWalks.map((walk) => `
        <article class="list-item">
            <header>
                <div>
                    <strong>${escapeHtml(walk.petName || "Paseo sin mascota")}</strong>
                    <div class="muted">${escapeHtml(walk.ownerName)}</div>
                </div>
                <span class="tag ${walk.status === "COMPLETED" ? "ok" : "warn"}">${walk.status}</span>
            </header>
            <div class="meta-line">
                <span>Inicio: ${formatInstant(walk.startedAt)}</span>
                <span>Tarifa: $${formatMoney(walk.agreedPrice)}</span>
            </div>
            <button data-walk-id="${walk.id}" class="icon-button">Ver mapa</button>
        </article>
    `).join("");

    el.walkerDogWalks.querySelectorAll("[data-walk-id]").forEach((button) => {
        button.addEventListener("click", async () => {
            await selectDogWalk(Number(button.dataset.walkId));
        });
    });
}

function renderAdminMetrics() {
    if (!state.adminMetrics) {
        el.adminMetrics.innerHTML = `<div class="empty-state">Sin métricas disponibles.</div>`;
        return;
    }

    const { http, database, pool, gps, collectedAt } = state.adminMetrics;
    const cards = [
        ["Requests", formatNumber(http.totalRequests), `${formatNumber(http.inFlightRequests)} activos`],
        ["Errores 5xx", formatNumber(http.serverErrorResponses), `${formatNumber(http.clientErrorResponses)} errores 4xx`],
        ["Transacciones", formatNumber(database.committedTransactions), `${formatNumber(database.rolledBackTransactions)} rollback`],
        ["Conexiones DB", formatNumber(database.openConnections), `${formatNumber(database.idleInTransactionConnections)} idle tx`],
        ["Pool Hikari", `${formatNumber(pool.activeConnections)}/${formatNumber(pool.maxPoolSize)}`, `${formatNumber(pool.threadsAwaitingConnection)} esperando`],
        ["GPS recibidos", formatNumber(gps.receivedLocations), `${formatNumber(gps.persistedLocations)} persistidos · ${formatNumber(gps.rejectedLocations)} rechazados`],
        ["GPS fallidos", formatNumber(gps.failedTasks), "errores o falta de capacidad; ACK positivo omitido"],
        ["GPS drops", formatNumber(gps.droppedTasks), "executor async"],
        ["GPS queue", gps.messageQueueEnabled ? "Activa" : "Inactiva", `${formatNumber(gps.messageQueueDepth)} pendientes · ${formatNumber(gps.droppedMessages)} drops`]
    ];

    el.adminMetrics.innerHTML = `
        <div class="metrics-head">
            <h4>Salud del sistema</h4>
            <span class="muted">${formatInstant(collectedAt)}</span>
        </div>
        ${cards.map(([label, value, detail]) => `
            <article class="metric-card">
                <span>${label}</span>
                <strong>${value}</strong>
                <small>${detail}</small>
            </article>
        `).join("")}
    `;
}

function renderAdminWalkers() {
    if (!state.adminWalkers?.length) {
        el.adminWalkers.innerHTML = `<div class="empty-state">No hay perfiles para administrar.</div>`;
        return;
    }
    el.adminWalkers.innerHTML = state.adminWalkers.map((walker) => `
        <article class="list-item">
            <header>
                <div>
                    <strong>${escapeHtml(walker.name)}</strong>
                    <div class="muted">${escapeHtml(walker.email)}</div>
                </div>
                <span class="tag ${walker.approvalStatus === "APPROVED" ? "ok" : "warn"}">${walker.approvalStatus}</span>
            </header>
            <div class="meta-line">
                <span>${escapeHtml(walker.neighborhood || "Sin zona")}</span>
                <span>$${formatMoney(walker.basePrice)}</span>
                <span>${walker.active ? "Activo" : "Inactivo"}</span>
            </div>
            <div class="panel-actions">
                <button data-admin-action="approve" data-walker-id="${walker.id}" class="icon-button">Aprobar</button>
                <button data-admin-action="reject" data-walker-id="${walker.id}" class="icon-button">Rechazar</button>
                <button data-admin-action="toggle" data-walker-id="${walker.id}" class="icon-button">${walker.active ? "Desactivar" : "Activar"}</button>
                <button data-admin-action="delete" data-walker-id="${walker.id}" class="danger">Eliminar</button>
            </div>
        </article>
    `).join("");

    el.adminWalkers.querySelectorAll("[data-admin-action]").forEach((button) => {
        button.addEventListener("click", () => handleAdminWalkerAction(button.dataset.adminAction, Number(button.dataset.walkerId)));
    });
}

async function createWalkerByAdmin(event) {
    event.preventDefault();
    const payload = normalizeNumbers(formToObject(event.currentTarget), ["basePrice"]);
    await api("/api/admin/walkers", {
        method: "POST",
        body: JSON.stringify(payload)
    });
    event.currentTarget.reset();
    toast("Paseador registrado desde backend.");
    await refreshDashboard();
}

async function handleAdminWalkerAction(action, walkerId) {
    const walker = state.adminWalkers.find((item) => item.id === walkerId);
    if (!walker) {
        return;
    }
    if (action === "delete") {
        await api(`/api/admin/walkers/${walkerId}`, { method: "DELETE" });
        toast("Paseador eliminado.");
        await refreshDashboard();
        return;
    }

    const payload = {
        name: walker.name,
        email: walker.email,
        phone: walker.phone,
        bio: walker.bio,
        neighborhood: walker.neighborhood,
        experienceYears: walker.experienceYears,
        basePrice: walker.basePrice,
        priceNotes: walker.priceNotes,
        services: walker.services,
        availability: walker.availability,
        active: action === "toggle" ? !walker.active : walker.active,
        approvalStatus: action === "approve"
            ? "APPROVED"
            : action === "reject"
                ? "REJECTED"
                : walker.approvalStatus
    };

    await api(`/api/admin/walkers/${walkerId}`, {
        method: "PUT",
        body: JSON.stringify(payload)
    });
    toast("Perfil de paseador actualizado.");
    await refreshDashboard();
}

async function selectRequest(requestId) {
    await loadForSession(() => fetchRequestDetails(requestId), async ([request, messages]) => {
        state.selectedRequest = request;
        renderRequestDetail(messages);
        if (request.activeDogWalkId) {
            await selectDogWalk(request.activeDogWalkId);
        }
    });
}

function fetchRequestDetails(requestId) {
    const path = `/api/walk-requests/${requestId}`;
    return Promise.all([api(path), api(`${path}/messages`)]);
}

function renderRequestDetail(messages = []) {
    if (!state.selectedRequest) {
        el.conversationPanel.hidden = true;
        return;
    }

    const request = state.selectedRequest;
    el.conversationPanel.hidden = false;
    el.conversationTitle.textContent = `Solicitud #${request.id} · ${request.petName || "Sin mascota"}`;
    el.requestDetail.innerHTML = `
        <strong>Paseador:</strong> ${escapeHtml(request.walkerName)}<br>
        <strong>Dueño:</strong> ${escapeHtml(request.ownerName)}<br>
        <strong>Fecha solicitada:</strong> ${formatDateTime(request.requestedStart)}<br>
        <strong>Duración:</strong> ${request.durationMinutes ? request.durationMinutes + " min" : "Por definir"}<br>
        <strong>Dirección:</strong> ${escapeHtml(request.serviceAddress || "Por definir")}<br>
        <strong>Presupuesto dueño:</strong> $${formatMoney(request.ownerBudget)}<br>
        <strong>Tarifa paseador:</strong> $${formatMoney(request.walkerQuotedPrice)}<br>
        <strong>Estado:</strong> ${formatRequestStatus(request.status)}
    `;

    el.requestActions.innerHTML = "";
    renderRequestActions(request);
    renderMessages(messages);
}

function renderRequestActions(request) {
    const fragment = document.createDocumentFragment();
    const isCurrentSession = captureSession();

    if (state.me.role === "WALKER") {
        const wrapper = document.createElement("form");
        wrapper.className = "inline-grid";
        wrapper.innerHTML = `
            <label class="field-label">Tu propuesta de tarifa
                <input name="walkerQuotedPrice" type="number" min="0" step="0.01" value="${request.walkerQuotedPrice ?? ""}" placeholder="Tarifa propuesta">
            </label>
            <select name="status">
                <option value="NEGOTIATING" ${request.status === "NEGOTIATING" ? "selected" : ""}>En negociación</option>
                <option value="ACCEPTED" ${request.status === "ACCEPTED" ? "selected" : ""}>Aceptar condiciones</option>
                <option value="REJECTED" ${request.status === "REJECTED" ? "selected" : ""}>Rechazar</option>
            </select>
            <button type="submit">Guardar respuesta</button>
        `;
        wrapper.addEventListener("submit", async (event) => {
            event.preventDefault();
            if (!isCurrentSession()) return;
            const payload = normalizeNumbers(formToObject(event.currentTarget), ["walkerQuotedPrice"]);
            await loadForSession(() => api(`/api/walk-requests/${request.id}/quote`, {
                method: "PUT",
                body: JSON.stringify(payload)
            }), async () => {
                toast("Tarifa o estado actualizados.");
                await refreshDashboard();
            });
        });
        fragment.appendChild(wrapper);

        if (request.status === "ACCEPTED" || request.status === "NEGOTIATING") {
            const startButton = document.createElement("button");
            startButton.textContent = "Iniciar paseo";
            startButton.className = "icon-button";
            startButton.addEventListener("click", async () => {
                if (!isCurrentSession()) return;
                await loadForSession(() => api(`/api/walk-requests/${request.id}/start`, { method: "POST" }), async (walk) => {
                    toast("Paseo iniciado.");
                    await refreshDashboard();
                    if (isCurrentSession()) await selectDogWalk(walk.id);
                });
            });
            fragment.appendChild(startButton);
        }
    }

    if (state.me.role !== "WALKER") {
        ["ACCEPTED", "REJECTED", "CANCELLED"].forEach((status) => {
            const button = document.createElement("button");
            button.textContent = status === "ACCEPTED" ? "Aceptar propuesta" : status === "REJECTED" ? "Rechazar" : "Cancelar";
            button.className = status === "ACCEPTED" ? "" : "icon-button";
            button.addEventListener("click", async () => {
                if (!isCurrentSession()) return;
                await loadForSession(() => api(`/api/walk-requests/${request.id}/decision`, {
                    method: "PUT",
                    body: JSON.stringify({ status })
                }), async () => {
                    toast("Estado de la solicitud actualizado.");
                    await refreshDashboard();
                });
            });
            fragment.appendChild(button);
        });
    }

    el.requestActions.appendChild(fragment);
}

function renderMessages(messages) {
    if (!messages.length) {
        el.messagesList.innerHTML = `<div class="empty-state">Todavía no hay mensajes en esta solicitud.</div>`;
        return;
    }
    el.messagesList.innerHTML = messages.map((message) => `
        <article class="message-item">
            <strong>${escapeHtml(message.senderName)}</strong>
            <div>${escapeHtml(message.body)}</div>
            <small>${formatInstant(message.createdAt)}</small>
        </article>
    `).join("");
}

async function sendMessage(event) {
    event.preventDefault();
    const requestId = state.selectedRequest?.id;
    if (!requestId) {
        toast("Selecciona una solicitud primero.");
        return;
    }
    const form = event.currentTarget;
    const payload = formToObject(form);
    await loadForSession(() => api(`/api/walk-requests/${requestId}/messages`, {
        method: "POST",
        body: JSON.stringify(payload)
    }), async () => {
        if (state.selectedRequest?.id !== requestId) return;
        form.reset();
        await refreshSelectedRequestMessages();
    });
}

async function refreshSelectedRequestMessages() {
    const requestId = state.selectedRequest?.id;
    if (!requestId || !state.token) {
        return;
    }
    try {
        await loadForSession(() => fetchRequestDetails(requestId), ([request, messages]) => {
            if (state.selectedRequest?.id !== requestId) return;
            state.selectedRequest = request;
            renderRequestDetail(messages);
        });
    } catch (error) {
        console.warn(error);
    }
}

async function selectDogWalk(dogWalkId) {
    await loadForSession(() => fetchDogWalkDetails(dogWalkId), ([walk, positions]) => {
        state.selectedWalk = walk;
        renderSelectedWalk(positions);
    });
}

function fetchDogWalkDetails(dogWalkId) {
    const path = `/api/dog-walks/${dogWalkId}`;
    return Promise.all([api(path), api(`${path}/positions`)]);
}

function renderSelectedWalk(positions) {
    if (!state.selectedWalk) {
        el.mapPanel.hidden = true;
        return;
    }

    el.mapPanel.hidden = false;
    el.mapTitle.textContent = `Mapa del paseo #${state.selectedWalk.id}`;
    el.mapMeta.innerHTML = `
        <strong>Mascota:</strong> ${escapeHtml(state.selectedWalk.petName || "Sin mascota")}<br>
        <strong>Paseador:</strong> ${escapeHtml(state.selectedWalk.walkerName)}<br>
        <strong>Dueño:</strong> ${escapeHtml(state.selectedWalk.ownerName)}<br>
        <strong>Estado:</strong> ${state.selectedWalk.status}<br>
        <strong>Última posición:</strong> ${state.selectedWalk.lastPosition
            ? `${state.selectedWalk.lastPosition.latitude.toFixed(5)}, ${state.selectedWalk.lastPosition.longitude.toFixed(5)}`
            : "Sin posiciones aún"}
    `;

    const walkerUserSelected = state.me
        && state.selectedWalk
        && state.me.walkerProfileId
        && state.me.walkerProfileId === state.selectedWalk.walkerProfileId;

    el.sendMyPositionBtn.hidden = !walkerUserSelected || state.selectedWalk.status !== "IN_PROGRESS";
    el.completeWalkBtn.hidden = !walkerUserSelected || state.selectedWalk.status !== "IN_PROGRESS";

    renderDogWalkMap(positions);
}

async function refreshSelectedWalkMap() {
    const dogWalkId = state.selectedWalk?.id;
    if (!dogWalkId || !state.token) {
        return;
    }
    try {
        await loadForSession(() => fetchDogWalkDetails(dogWalkId), ([walk, positions]) => {
            if (state.selectedWalk?.id !== dogWalkId) return;
            state.selectedWalk = walk;
            renderSelectedWalk(positions);
        });
    } catch (error) {
        console.warn(error);
    }
}

function renderDogWalkMap(positions) {
    if (!state.map) {
        state.map = L.map("walkMap");
        L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
            maxZoom: 19,
            attribution: "&copy; OpenStreetMap"
        }).addTo(state.map);
        state.map.setView([4.711, -74.0721], 12);
    }

    state.mapMarkers.forEach((marker) => marker.remove());
    state.mapMarkers = [];
    if (state.mapLine) {
        state.mapLine.remove();
        state.mapLine = null;
    }

    if (!positions.length) {
        state.map.invalidateSize();
        return;
    }

    const latLngs = positions.map((position) => [position.latitude, position.longitude]);
    const routeColor = document.body.dataset.theme === "firuapp" ? "#1260d8" : "#166534";
    state.mapLine = L.polyline(latLngs, { color: routeColor, weight: 4 }).addTo(state.map);
    latLngs.forEach((latLng, index) => {
        const marker = L.circleMarker(latLng, {
            radius: index === latLngs.length - 1 ? 7 : 5,
            color: index === latLngs.length - 1 ? "#b91c1c" : routeColor,
            fillOpacity: 0.9
        }).addTo(state.map);
        state.mapMarkers.push(marker);
    });
    state.map.fitBounds(state.mapLine.getBounds(), { padding: [24, 24] });
    state.map.invalidateSize();
}

async function sendCurrentPosition() {
    const dogWalkId = state.selectedWalk?.id;
    if (!dogWalkId) {
        return;
    }
    if (!navigator.geolocation) {
        toast("El navegador no soporta geolocalización.");
        return;
    }

    const isCurrentSession = captureSession();
    navigator.geolocation.getCurrentPosition(async (position) => {
        if (!isCurrentSession() || state.selectedWalk?.id !== dogWalkId) return;
        try {
            await api(`/api/dog-walks/${dogWalkId}/positions`, {
                method: "POST",
                body: JSON.stringify({
                    latitude: position.coords.latitude,
                    longitude: position.coords.longitude
                })
            });
            if (!isCurrentSession() || state.selectedWalk?.id !== dogWalkId) return;
            toast("Posición enviada.");
            await refreshSelectedWalkMap();
        } catch (error) {
            if (isCurrentSession()) toast(error.message);
        }
    }, () => {
        if (isCurrentSession()) toast("No fue posible obtener tu posición.");
    }, { enableHighAccuracy: true });
}

async function completeSelectedWalk() {
    if (!state.selectedWalk) {
        return;
    }
    await loadForSession(() => api(`/api/dog-walks/${state.selectedWalk.id}/complete`, { method: "POST" }), async () => {
        toast("Paseo marcado como finalizado.");
        await refreshDashboard();
    });
}

function formToObject(form) {
    return Object.fromEntries(new FormData(form).entries());
}

function normalizeNumbers(payload, numberFields) {
    numberFields.forEach((field) => {
        if (payload[field] === "" || payload[field] == null) {
            delete payload[field];
            return;
        }
        payload[field] = Number(payload[field]);
    });
    return payload;
}

function formatRequestStatus(status) {
    const labels = {
        PENDING: "Nueva",
        NEGOTIATING: "En negociación",
        ACCEPTED: "Aceptada",
        REJECTED: "Rechazada",
        IN_PROGRESS: "En curso",
        COMPLETED: "Completada",
        CANCELLED: "Cancelada"
    };
    return labels[status] || status || "Sin estado";
}

function formatMoney(value) {
    if (value == null || Number.isNaN(Number(value))) {
        return "0";
    }
    return Number(value).toLocaleString("es-CO", { maximumFractionDigits: 0 });
}

function formatNumber(value) {
    return Number(value || 0).toLocaleString("es-CO");
}

function formatKm(value) {
    return Number(value || 0).toLocaleString("es-CO", {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2
    });
}

function formatDate(value) {
    if (!value) {
        return "Sin fecha";
    }
    const date = new Date(`${value}T00:00:00`);
    if (Number.isNaN(date.getTime())) {
        return value;
    }
    return date.toLocaleDateString("es-CO", { month: "short", day: "numeric" });
}

function formatWeekday(value) {
    const labels = {
        MONDAY: "Lunes",
        TUESDAY: "Martes",
        WEDNESDAY: "Miércoles",
        THURSDAY: "Jueves",
        FRIDAY: "Viernes",
        SATURDAY: "Sábado",
        SUNDAY: "Domingo"
    };
    return labels[value] || value || "Día";
}

function formatDateTime(value) {
    if (!value) {
        return "Sin fecha";
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return value;
    }
    return date.toLocaleString("es-CO");
}

function formatInstant(value) {
    if (!value) {
        return "Sin fecha";
    }
    return new Date(value).toLocaleString("es-CO");
}

function escapeHtml(value) {
    return String(value ?? "")
        .replaceAll("&", "&amp;")
        .replaceAll("<", "&lt;")
        .replaceAll(">", "&gt;")
        .replaceAll('"', "&quot;")
        .replaceAll("'", "&#039;");
}

function toast(message) {
    el.toast.hidden = false;
    el.toast.textContent = message;
    clearTimeout(toast._timer);
    toast._timer = setTimeout(() => {
        el.toast.hidden = true;
    }, 3000);
}
