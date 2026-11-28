const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const appPath = resolve(__dirname, "../../main/resources/static/app.js");
const appSource = readFileSync(appPath, "utf8");
const group = {
    id: 17,
    groupName: "Find Milo",
    description: "Original description",
    status: "ACTIVE",
    visibility: "PRIVATE",
    activeMember: true,
    canManageMembers: true
};
const messagePath = `/api/search-groups/${group.id}/messages`;

class ElementStub {
    constructor() {
        this.dataset = {};
        this.childrenBySelector = new Map();
        this.listeners = new Map();
    }

    set innerHTML(markup) {
        this.markup = markup;
        this.childrenBySelector.clear();
    }

    get innerHTML() {
        return this.markup;
    }

    querySelector(selector) {
        return this.childrenBySelector.get(selector) ?? null;
    }

    querySelectorAll() {
        return [];
    }

    addEventListener(event, listener) {
        this.listeners.set(event, listener);
    }

    setAttribute() {}
}

async function openApp(handleRequest) {
    const elements = new Map();
    const pollers = [];
    const element = (selector) => {
        if (!elements.has(selector)) elements.set(selector, new ElementStub());
        return elements.get(selector);
    };
    const context = vm.createContext({
        console,
        document: {
            body: new ElementStub(),
            getElementById: element,
            querySelector: element,
            querySelectorAll: () => []
        },
        localStorage: { getItem: () => null },
        setInterval: (callback) => pollers.push(callback),
        setTimeout: () => 0,
        clearTimeout: () => {},
        Headers,
        FormData: class {
            constructor(form) {
                this.fields = form.fields;
            }

            entries() {
                return Object.entries(this.fields);
            }
        },
        fetch: async (path, options) => {
            const url = new URL(path, "https://firuapp.test");
            let data = await handleRequest(url, options);
            if (data === undefined) {
                if (["/api/public/walkers", "/api/search-groups/my/rejoin-options", "/api/dog-walks", "/api/alerts"]
                    .includes(url.pathname)) {
                    data = [];
                } else if (url.pathname === "/api/search-groups") {
                    data = [group];
                } else {
                    throw new Error(`Unexpected request to ${url.pathname}`);
                }
            }
            return new Response(JSON.stringify(data));
        }
    });
    const run = (script) => vm.runInContext(script, context, { filename: appPath });
    run(appSource);
    await afterAsyncEvents();
    run(`state.token = "test-token"; state.me = { id: 5, name: "Volunteer", role: "ADMIN" };`);
    return { element, pollers, run };
}

function afterAsyncEvents() {
    return new Promise((done) => setImmediate(done));
}

function deferredResponse() {
    let resolveResponse;
    let rejectResponse;
    const promise = new Promise((resolve, reject) => {
        resolveResponse = resolve;
        rejectResponse = reject;
    });
    return { promise, resolve: resolveResponse, reject: rejectResponse };
}

function mountGroupChat(app) {
    const groupList = app.element("searchGroupsList");
    assert.ok(groupList.innerHTML.includes(`data-group-chat="${group.id}"`));
    const chat = new ElementStub();
    chat.innerHTML = "";
    groupList.childrenBySelector.set(`[data-group-chat="${group.id}"]`, chat);
    return chat;
}

function clickGroupChat(app, page) {
    const button = new ElementStub();
    button.dataset = { groupAction: "chat", groupId: String(group.id) };
    if (page !== undefined) button.dataset.messagePage = String(page);
    return app.element("searchGroupsPanel").listeners.get("click")({
        target: { closest: (selector) => selector === "[data-group-action]" ? button : null }
    });
}

function chatMessage(id, body) {
    return { id, body, senderName: "Volunteer", createdAt: "2026-11-27T16:00:00Z" };
}

test("inbox polling refreshes requests and preserves a group edit draft", async () => {
    const app = await openApp((url) => {
        if (url.pathname === "/api/walk-requests") {
            return [{ id: 9, status: "PENDING", petName: "New request pet" }];
        }
    });
    await app.run("loadSearchGroups()");
    const groupList = app.element("searchGroupsList");
    const descriptionSelector = 'textarea[name="description"]';
    assert.match(groupList.innerHTML, /name="description"/);
    const draft = { value: "Meet at the north entrance" };
    groupList.childrenBySelector.set(descriptionSelector, draft);

    for (const poll of app.pollers) poll();
    await afterAsyncEvents();

    assert.match(app.element("ownerRequests").innerHTML, /New request pet/);
    assert.equal(groupList.querySelector(descriptionSelector), draft);
    assert.equal(draft.value, "Meet at the north entrance");
});

test("an older group response cannot replace the result of a newer refresh", async () => {
    const olderResponse = deferredResponse();
    let groupRequests = 0;
    const app = await openApp((url) => {
        if (url.pathname === "/api/search-groups") {
            return groupRequests++ === 0 ? olderResponse.promise : [{ ...group, groupName: "New listing" }];
        }
    });

    const first = app.run("loadSearchGroups()");
    await app.run("loadSearchGroups()");
    const groupList = app.element("searchGroupsList");
    assert.match(groupList.innerHTML, /New listing/);

    olderResponse.resolve([{ ...group, groupName: "Old listing" }]);
    await first;

    assert.match(groupList.innerHTML, /New listing/);
    assert.doesNotMatch(groupList.innerHTML, /Old listing/);
});

test("loading group chat shows history after a group card refresh", async () => {
    const history = deferredResponse();
    const app = await openApp((url) => {
        if (url.pathname === `${messagePath}/latest`) return history.promise;
    });
    await app.run("loadSearchGroups()");
    mountGroupChat(app);
    const load = clickGroupChat(app);

    await app.run("loadSearchGroups()");
    const currentChat = mountGroupChat(app);
    history.resolve({ page: 0, messages: [chatMessage(1, "History carried over")] });
    await load;

    assert.match(currentChat.innerHTML, /History carried over/);
});

test("chat history from an earlier session never paints the replacement card", async () => {
    const history = deferredResponse();
    const app = await openApp((url) => {
        if (url.pathname === `${messagePath}/latest`) return history.promise;
    });
    await app.run("loadSearchGroups()");
    mountGroupChat(app);
    const load = clickGroupChat(app);

    app.run('state.token = "other-token"; state.me = { id: 6, name: "Other volunteer", role: "USER" };');
    await app.run("loadSearchGroups()");
    const currentChat = mountGroupChat(app);
    history.resolve({ page: 0, messages: [chatMessage(1, "Earlier account history")] });
    await load;

    assert.equal(currentChat.innerHTML, "");
});

for (const result of ["response", "error"]) {
    test(`an older chat ${result} cannot override newer history on a refreshed group card`, async () => {
        const earlierHistory = deferredResponse();
        const app = await openApp((url) => {
            if (url.pathname === `${messagePath}/latest`) return earlierHistory.promise;
            if (url.pathname === messagePath) return [chatMessage(1, "Newer history dialog")];
        });
        await app.run("loadSearchGroups()");
        mountGroupChat(app);
        const earlierLoad = clickGroupChat(app);

        await app.run("loadSearchGroups()");
        const currentChat = mountGroupChat(app);
        await clickGroupChat(app, 0);
        if (result === "response") {
            earlierHistory.resolve({ page: 0, messages: [chatMessage(2, "Superseded history dialog")] });
        } else {
            earlierHistory.reject(new Error("Earlier history request failed"));
        }
        await earlierLoad;

        assert.match(currentChat.innerHTML, /Newer history dialog/);
        assert.doesNotMatch(currentChat.innerHTML, /Superseded history dialog/);
        assert.notEqual(app.element("toast").textContent, "Earlier history request failed");
    });
}

test("sending the 51st chat message shows it after the group card refreshes", async () => {
    const savedMessages = Array.from({ length: 50 }, (_, i) => chatMessage(i + 1, `History message ${i + 1}`));
    const postSendHistory = deferredResponse();
    let postSendHistoryRequested = false;
    const app = await openApp((url, options) => {
        if (url.pathname === `${messagePath}/latest`) {
            if (savedMessages.length === 50) return { page: 0, messages: savedMessages.slice() };
            postSendHistoryRequested = true;
            return postSendHistory.promise;
        }
        if (url.pathname === messagePath && options.method === "POST") {
            const { body } = JSON.parse(options.body);
            const saved = chatMessage(51, body);
            savedMessages.push(saved);
            return saved;
        }
    });
    await app.run("loadSearchGroups()");
    const groupList = app.element("searchGroupsList");
    const chat = mountGroupChat(app);
    await clickGroupChat(app);
    assert.match(chat.innerHTML, /History message 50/);

    const message = "I checked the river path";
    const form = new ElementStub();
    form.dataset = { groupForm: "message", groupId: String(group.id) };
    form.fields = { body: message };
    form.reset = () => { form.fields.body = ""; };
    form.childrenBySelector.set('button[type="submit"]', new ElementStub());
    const send = groupList.listeners.get("submit")({
        target: { closest: (selector) => selector === "[data-group-form]" ? form : null },
        preventDefault() {}
    });
    await afterAsyncEvents();
    assert.ok(postSendHistoryRequested);

    await app.run("loadSearchGroups()");
    const currentChat = mountGroupChat(app);
    postSendHistory.resolve({ page: 1, messages: [savedMessages.at(-1)] });
    await send;

    assert.equal(savedMessages.at(-1).body, message);
    assert.match(currentChat.innerHTML, /I checked the river path/);
    assert.doesNotMatch(currentChat.innerHTML, /History message 1</);
});
