const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const appPath = resolve(__dirname, "../../main/resources/static/app.js");
const source = readFileSync(appPath, "utf8");
const tokenKey = "pettrackerToken";
const account = { id: 7, name: "Camila", email: "camila@example.com", role: "WALKER", walkerProfileId: 12 };

class ElementStub extends EventTarget {
    constructor() {
        super();
        this.dataset = {};
        this.fields = {};
        this.submitButton = { disabled: false };
        this.resets = 0;
        this.children = [];
    }

    addEventListener(type, listener) {
        super.addEventListener(type, (event) => {
            this.lastEvent = Promise.resolve(listener(event));
        });
    }

    querySelector(selector) {
        assert.equal(selector, 'button[type="submit"]');
        return this.submitButton;
    }

    querySelectorAll() {
        return [];
    }

    appendChild(child) {
        this.children.push(child);
    }

    set innerHTML(value) {
        this.markup = value;
        this.children = [];
    }

    get innerHTML() {
        return this.markup;
    }

    setAttribute() {}

    reset() {
        this.resets++;
        this.fields = {};
    }
}

const response = (status, body) => new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" }
});

async function openApp(respond, initialToken, geolocation) {
    const storage = new Map(initialToken ? [[tokenKey, initialToken]] : []);
    const nodes = new Map();
    const requestLog = [];
    const warnings = [];
    let mapRemovals = 0;
    const node = (id) => {
        if (!nodes.has(id)) nodes.set(id, new ElementStub());
        return nodes.get(id);
    };
    const context = vm.createContext({
        console: { ...console, warn: (error) => warnings.push(error) },
        navigator: { geolocation },
        Headers,
        FormData: class {
            constructor(form) {
                this.fields = form.fields;
            }

            entries() {
                return Object.entries(this.fields);
            }
        },
        document: {
            body: new ElementStub(),
            getElementById: node,
            querySelector: node,
            querySelectorAll: () => [],
            createDocumentFragment: () => new ElementStub(),
            createElement: () => new ElementStub()
        },
        localStorage: {
            getItem: (key) => storage.get(key) ?? null,
            setItem: (key, value) => storage.set(key, value),
            removeItem: (key) => storage.delete(key)
        },
        setInterval: () => 0,
        setTimeout: () => 0,
        clearTimeout: () => {},
        L: {
            map: () => ({ setView() {}, invalidateSize() {}, remove: () => mapRemovals++ }),
            tileLayer: () => ({ addTo() {} })
        },
        fetch: async (path, options) => {
            const request = {
                path,
                method: options.method || "GET",
                accept: options.headers.get("Accept"),
                authorization: options.headers.get("Authorization"),
                body: options.body ? JSON.parse(options.body) : undefined
            };
            requestLog.push(request);
            const result = await respond(request);
            if (result) return result;
            if (path === "/api/me") return response(200, account);
            if (path === "/api/walkers/me") return response(200, null);
            const listEndpoints = [
                "/api/public/walkers",
                "/api/walk-requests",
                "/api/dog-walks",
                "/api/alerts",
                "/api/search-groups",
                "/api/search-groups/my/rejoin-options"
            ];
            if (listEndpoints.includes(path.split("?")[0])) {
                return response(200, []);
            }
            throw new Error(`Unexpected request to ${path}`);
        }
    });

    const run = (js) => vm.runInContext(js, context, { filename: appPath });
    run(source);
    await new Promise((done) => setImmediate(done));
    return { node, requestLog, storage, run, warnings, mapRemovals: () => mapRemovals };
}

function submit(form, fields) {
    if (fields) form.fields = fields;
    form.dispatchEvent(new Event("submit", { cancelable: true }));
    return form.lastEvent;
}

test("registration submits without an old token and resets the form once", async () => {
    let finishRegistration;
    const registrationResponse = new Promise((resolveResponse) => {
        finishRegistration = resolveResponse;
    });
    const app = await openApp(({ path }) => path === "/api/auth/register" ? registrationResponse : undefined, "old-token");
    const form = app.node("ownerRegisterForm");
    const registration = submit(form, { name: "Camila", email: account.email, password: "test-password" });
    assert.equal(form.submitButton.disabled, true);
    await submit(form);
    finishRegistration(response(201, { emailSent: true, message: "Check your inbox." }));
    await registration;

    const registrations = app.requestLog.filter((entry) => entry.path === "/api/auth/register");
    assert.equal(registrations.length, 1);
    assert.equal(registrations[0].authorization, null);
    assert.equal(registrations[0].body.email, account.email);
    assert.equal(form.resets, 1);
    assert.equal(form.submitButton.disabled, false);
    assert.equal(app.node("toast").textContent, "Check your inbox.");
});

test("login attaches the replacement token to the session lookup and renders the dashboard", async () => {
    const app = await openApp(({ path }) =>
        path === "/api/auth/login" ? response(200, { token: "new-token" }) : undefined, "old-token");
    const form = app.node("loginForm");
    await submit(form, { email: account.email, password: "test-password" });

    const signIn = app.requestLog.find(({ path }) => path === "/api/auth/login");
    const session = app.requestLog.filter(({ path }) => path === "/api/me").at(-1);
    assert.equal(signIn.authorization, null);
    assert.equal(signIn.accept, "application/json");
    assert.equal(session.accept, "application/json");
    assert.equal(session.authorization, "Bearer new-token");
    assert.equal(app.storage.get(tokenKey), "new-token");
    assert.equal(form.resets, 1);
    assert.equal(form.submitButton.disabled, false);
    assert.equal(app.node("dashboardBand").hidden, false);
    assert.equal(app.node("dashboardGreeting").textContent, "Hola, Camila");
    assert.match(app.node("sessionStatus").innerHTML, /Camila/);
    assert.equal(app.node("toast").textContent, "Sesión iniciada.");
});

test("resending confirmation displays the delivery result without sending a token", async () => {
    const message = "A new confirmation email has been sent.";
    const app = await openApp(({ path }) =>
        path === "/api/auth/resend-verification" ? response(200, { emailSent: true, message }) : undefined, "old-token");
    const form = app.node("resendVerificationForm");
    await submit(form, { email: account.email });

    const resend = app.requestLog.find(({ path }) => path === "/api/auth/resend-verification");
    assert.equal(resend.authorization, null);
    assert.equal(resend.body.email, account.email);
    assert.equal(app.node("toast").textContent, message);
    assert.equal(form.submitButton.disabled, false);
});

for (const [formId, path, message] of [
    ["ownerRegisterForm", "/api/auth/register", "An account already exists."],
    ["loginForm", "/api/auth/login", "Invalid credentials"],
    ["resendVerificationForm", "/api/auth/resend-verification", "Please try again later."]
]) {
    test(`${formId} shows the API error and allows retry`, async () => {
        const app = await openApp((request) => request.path === path ? response(400, { error: message }) : undefined);
        const form = app.node(formId);
        await submit(form, { email: account.email });

        assert.equal(app.node("toast").textContent, message);
        assert.equal(form.submitButton.disabled, false);
        assert.equal(form.resets, 0);
        assert.equal(form.fields.email, account.email);
        assert.equal(app.storage.has(tokenKey), false);
    });
}

test("an optional dashboard failure does not sign out a validated session", async () => {
    const app = await openApp(({ path }) => {
        if (path === "/api/public/walkers") return new Response("Unavailable", { status: 503 });
        if (path === "/api/walk-requests") return response(200, [{ id: 8, petName: "Milo", status: "PENDING" }]);
    }, "valid-token");

    assert.equal(app.storage.get(tokenKey), "valid-token");
    assert.equal(app.node("dashboardBand").hidden, false);
    assert.match(app.node("walkerRequests").innerHTML, /Milo/);
    assert.equal(app.node("toast").textContent, "No se pudieron cargar algunos datos del panel.");
});

test("a rejected session lookup clears the stored token", async () => {
    const app = await openApp(({ path }) =>
        path === "/api/me" ? response(401, { error: "Session expired" }) : undefined, "expired-token");

    assert.equal(app.storage.has(tokenKey), false);
    assert.equal(app.node("sessionStatus").textContent, "No has iniciado sesión.");
    assert.equal(app.node("toast").textContent, "Session expired");
    const walkers = app.requestLog.find(({ path }) => path === "/api/public/walkers");
    assert.equal(walkers.authorization, null);
});

const replacementAccount = { ...account, id: 8, name: "Sofia", email: "sofia@example.com" };
const firstRequest = { id: 41, walkerProfileId: account.walkerProfileId, status: "ACCEPTED", petName: "First pet", serviceAddress: "First home" };
const firstWalk = { id: 42, status: "IN_PROGRESS", petName: "First pet" };

function accountSwitchResponse({ path, authorization }) {
    if (path === "/api/auth/login") return response(200, { token: "next-token" });
    if (path === "/api/me" && authorization === "Bearer next-token") {
        return response(200, replacementAccount);
    }
}

test("signing in as another account clears the open conversation, map, and old protected markup", async () => {
    const app = await openApp((request) => {
        if (request.path === "/api/walk-requests/41") return response(200, firstRequest);
        if (request.path === "/api/walk-requests/41/messages") {
            return response(200, [{ body: "First private message", senderName: "Walker" }]);
        }
        if (request.path === "/api/dog-walks/42") return response(200, firstWalk);
        if (request.path === "/api/dog-walks/42/positions") return response(200, []);
        return accountSwitchResponse(request);
    }, "first-token");
    await app.run("selectRequest(41)");
    await app.run("selectDogWalk(42)");
    const messageForm = app.node("messageForm");
    messageForm.fields = { body: "First private draft" };
    const skippedLists = ["ownerRequests", "adminMetrics", "adminWalkers", "petsList"];
    skippedLists.forEach((id) => { app.node(id).innerHTML = "First private content"; });
    assert.equal(app.node("conversationPanel").hidden, false);
    assert.match(app.node("messagesList").innerHTML, /First private message/);
    assert.equal(app.node("mapPanel").hidden, false);

    await submit(app.node("loginForm"), { email: replacementAccount.email });

    assert.equal(app.node("dashboardGreeting").textContent, "Hola, Sofia");
    assert.equal(app.node("conversationPanel").hidden, true);
    assert.equal(app.node("mapPanel").hidden, true);
    assert.equal(app.node("requestDetail").innerHTML, "");
    assert.equal(app.node("messagesList").innerHTML, "");
    assert.equal(app.node("mapMeta").innerHTML, "");
    assert.equal(app.mapRemovals(), 1);
    assert.deepEqual(messageForm.fields, {});
    skippedLists.forEach((id) => assert.equal(app.node(id).innerHTML, ""));
});

test("stale protected results and errors cannot replace the new session or its toast", async () => {
    let finishAlerts;
    let finishMessages;
    let finishPositions;
    let finishCatalog;
    const pendingAlerts = new Promise((done) => { finishAlerts = done; });
    const pendingMessages = new Promise((done) => { finishMessages = done; });
    const pendingPositions = new Promise((done) => { finishPositions = done; });
    const pendingCatalog = new Promise((done) => { finishCatalog = done; });
    let holdNextAlerts = false;
    let holdNextCatalog = false;
    const app = await openApp((request) => {
        if (holdNextAlerts && request.path === "/api/alerts" && request.authorization === "Bearer first-token") {
            return pendingAlerts;
        }
        if (holdNextCatalog && request.path === "/api/public/walkers") {
            holdNextCatalog = false;
            return pendingCatalog;
        }
        if (request.path === "/api/walk-requests/41") return response(200, firstRequest);
        if (request.path === "/api/walk-requests/41/messages") return pendingMessages;
        if (request.path === "/api/dog-walks/42") return response(200, firstWalk);
        if (request.path === "/api/dog-walks/42/positions") return pendingPositions;
        return accountSwitchResponse(request);
    }, "first-token");
    holdNextAlerts = true;
    holdNextCatalog = true;
    const previousSession = app.run("Promise.all([loadAlerts(), selectRequest(41), selectDogWalk(42), loadPublicWalkers()])");

    await submit(app.node("loginForm"), { email: replacementAccount.email });
    finishAlerts(response(200, [{ id: 12, metadata: "First private alert" }]));
    finishMessages(response(403, { error: "First session error" }));
    finishPositions(response(200, []));
    finishCatalog(response(200, [{ id: 51, name: "Public walker" }]));
    await previousSession;

    assert.equal(app.node("dashboardGreeting").textContent, "Hola, Sofia");
    assert.equal(app.node("alertsPanel").hidden, true);
    assert.doesNotMatch(app.node("alertsList").innerHTML, /First private alert/);
    assert.equal(app.node("conversationPanel").hidden, true);
    assert.equal(app.node("mapPanel").hidden, true);
    assert.equal(app.run("state.selectedRequest"), null);
    assert.equal(app.run("state.selectedWalk"), null);
    assert.equal(app.node("toast").textContent, "Sesión iniciada.");
    assert.deepEqual(app.warnings, []);
    assert.match(app.node("walkersWall").innerHTML, /Public walker/);
});

test("pending start-walk and geolocation callbacks stay with the original session", async () => {
    let finishStart;
    let finishPosition;
    const pendingStart = new Promise((done) => { finishStart = done; });
    const geolocation = { getCurrentPosition: (done) => { finishPosition = done; } };
    const app = await openApp((request) => {
        if (request.path === "/api/walk-requests/41") return response(200, firstRequest);
        if (request.path === "/api/walk-requests/41/messages") return response(200, []);
        if (request.path === "/api/walk-requests/41/start") return pendingStart;
        if (request.path === "/api/dog-walks/42") return response(200, firstWalk);
        if (request.path === "/api/dog-walks/42/positions") return response(200, []);
        return accountSwitchResponse(request);
    }, "first-token", geolocation);
    await app.run("selectRequest(41)");
    await app.run("selectDogWalk(42)");
    const start = app.node("requestActions").children[0].children.find((node) => node.textContent === "Iniciar paseo");
    start.dispatchEvent(new Event("click"));
    await app.run("sendCurrentPosition()");

    await submit(app.node("loginForm"), { email: replacementAccount.email });
    finishStart(response(201, firstWalk));
    await finishPosition({ coords: { latitude: 4.7, longitude: -74.1 } });
    await start.lastEvent;

    const positionWrites = app.requestLog.filter(({ path, method }) => path.endsWith("/positions") && method === "POST");
    const replacementMapReads = app.requestLog.filter(({ path, authorization }) =>
        path.startsWith("/api/dog-walks/42") && authorization === "Bearer next-token");
    assert.equal(positionWrites.length, 0);
    assert.equal(replacementMapReads.length, 0);
    assert.equal(app.node("mapPanel").hidden, true);
    assert.equal(app.node("toast").textContent, "Sesión iniciada.");
});
