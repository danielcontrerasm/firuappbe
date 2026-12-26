const assert = require("node:assert/strict");
const test = require("node:test");
const { ElementStub, openApp: openTestApp, afterAsyncEvents, deferredResponse } = require("./app-harness.cjs");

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

async function openApp(handleRequest) {
    const app = await openTestApp(async (url, options) => {
        const result = await handleRequest(url, options);
        if (result === undefined && url.pathname === "/api/search-groups") return [group];
        return result;
    });
    app.run(`state.token = "test-token"; state.me = { id: 5, name: "Volunteer", role: "ADMIN" };`);
    return app;
}

function mountGroupPanel(app, attribute) {
    const groupList = app.element("searchGroupsList");
    const selector = `data-${attribute}="${group.id}"`;
    assert.ok(groupList.innerHTML.includes(selector));
    const panel = new ElementStub();
    panel.innerHTML = "";
    groupList.childrenBySelector.set(`[${selector}]`, panel);
    return panel;
}

function mountGroupChat(app) {
    return mountGroupPanel(app, "group-chat");
}

function clickButton(app, attribute, dataset) {
    const button = new ElementStub();
    button.dataset = dataset;
    return app.element("searchGroupsPanel").listeners.get("click")({
        target: { closest: (selector) => selector === `[data-${attribute}]` ? button : null }
    });
}

function groupForm(app, type, fields) {
    const form = new ElementStub();
    form.dataset = { groupForm: type, groupId: String(group.id) };
    form.fields = fields;
    form.reset = () => { form.fields = {}; };
    form.childrenBySelector.set('button[type="submit"]', new ElementStub());
    form.submit = () => app.element("searchGroupsList").listeners.get("submit")({
        target: { closest: (selector) => selector === "[data-group-form]" ? form : null },
        preventDefault() {}
    });
    return form;
}

function clickGroupChat(app, page) {
    const dataset = { groupAction: "chat", groupId: String(group.id) };
    if (page !== undefined) dataset.messagePage = String(page);
    return clickButton(app, "group-action", dataset);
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
    const chat = mountGroupChat(app);
    await clickGroupChat(app);
    assert.match(chat.innerHTML, /History message 50/);

    const message = "I checked the river path";
    const send = groupForm(app, "message", { body: message }).submit();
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

test("paging fetches only the requested list and keeps the other list's draft", async () => {
    const requests = [];
    const app = await openApp((url) => {
        if (url.pathname.startsWith("/api/search-groups")) requests.push(url.pathname + url.search);
        if (url.pathname.endsWith("/rejoin-options")) return [{ groupId: 20, groupName: "Find Max" }];
    });
    await app.run("loadSearchGroups()");
    requests.length = 0;
    const chat = mountGroupChat(app);
    await clickButton(app, "search-group-page", { searchGroupPage: "1", rejoinPage: "" });
    assert.equal(app.element("searchGroupsList").querySelector('[data-group-chat="17"]'), chat);
    await clickButton(app, "search-group-page", { searchGroupPage: "1" });
    assert.deepEqual(requests, [
        "/api/search-groups/my/rejoin-options?page=1&size=50",
        "/api/search-groups?page=1&size=50&view=compact"
    ]);
});

test("compact roster honors canRemove and discards a superseded response", async () => {
    const first = deferredResponse();
    const requests = [];
    const app = await openApp((url) => {
        if (url.pathname === "/api/search-groups") return [{ ...group, canViewRoster: true }];
        if (url.pathname.endsWith("/volunteers")) {
            requests.push(url.search);
            if (requests.length === 1) return first.promise;
            return [
                { userId: 1, userName: "Creator", canRemove: false },
                { userId: 2, userName: "Member", canRemove: true }
            ];
        }
    });
    await app.run("loadSearchGroups()");
    const roster = mountGroupPanel(app, "group-roster");
    const older = app.run('loadGroupRoster("17")');
    await app.run('loadGroupRoster("17", 1)');
    first.resolve([{ userId: 3, userName: "Superseded" }]);
    await older;
    assert.deepEqual(requests, ["?page=0&size=50&view=compact", "?page=1&size=50&view=compact"]);
    assert.match(roster.innerHTML, /Creator/);
    assert.match(roster.innerHTML, /data-user-id="2"/);
    assert.doesNotMatch(roster.innerHTML, /data-user-id="1"|Superseded/);
});

test("creator pages through pending requests and an earlier session cannot replace them", async () => {
    const second = deferredResponse();
    const requests = [];
    const app = await openApp((url) => {
        if (url.pathname === "/api/search-groups") return [{ ...group, canClose: true }];
        if (url.pathname.endsWith("/rejoin-requests")) {
            requests.push(url.search);
            if (requests.length === 2) return second.promise;
            return Array.from({ length: 50 }, (_, id) => ({ id, volunteerName: "Pending" }));
        }
    });
    await app.run("loadSearchGroups()");
    const panel = mountGroupPanel(app, "rejoin-request-list");
    await clickButton(app, "show-rejoin-requests", { showRejoinRequests: "17" });
    assert.match(panel.innerHTML, /data-show-rejoin-requests="17" data-pending-page="1"/);
    const load = clickButton(app, "show-rejoin-requests", { showRejoinRequests: "17", pendingPage: "1" });
    app.run('setToken("new-session"); state.me = { id: 5, role: "ADMIN" };');
    await app.run("loadSearchGroups()");
    const replacement = mountGroupPanel(app, "rejoin-request-list");
    second.resolve([{ id: 51, volunteerName: "Stale" }]);
    await load;
    assert.equal(replacement.innerHTML, "");
    assert.deepEqual(requests, ["?page=0&size=50", "?page=1&size=50"]);
});

test("edits only send changed fields, including clearing values, and skip unchanged forms", async () => {
    const edits = [];
    const app = await openApp((url, options) => {
        if (options.method === "PUT") {
            assert.equal(options.headers.get("Prefer"), "return=minimal");
            edits.push(JSON.parse(options.body));
            return group;
        }
    });
    await app.run("loadSearchGroups()");
    const edit = groupForm(app, "edit", {
        groupName: group.groupName, description: group.description, area: "", city: "", visibility: group.visibility
    });
    await edit.submit();
    assert.equal(edits.length, 0);
    edit.fields.description = "";
    await edit.submit();
    assert.deepEqual(edits, [{ description: "" }]);
});

test("duplicate submit sends once and a failed history refresh still acknowledges the message", async () => {
    let posts = 0;
    const saved = deferredResponse();
    const app = await openApp((url, options) => {
        if (url.pathname === messagePath && options.method === "POST") {
            posts++;
            return saved.promise;
        }
        if (url.pathname === messagePath + "/latest") throw new Error("Refresh failed");
    });
    await app.run("loadSearchGroups()");
    mountGroupChat(app);
    const form = groupForm(app, "message", { body: "Sent once" });
    const sends = [form.submit(), form.submit()];
    saved.resolve(chatMessage(1, "Sent once"));
    await Promise.all(sends);
    assert.equal(posts, 1);
    assert.deepEqual(form.fields, {});
    assert.match(app.element("toast").textContent, /Mensaje enviado.*historial/);
});

test("a confirmed rejoin stays resolved if refreshing the list fails", async () => {
    const app = await openApp((url) => {
        if (url.pathname.endsWith("/approve")) return { status: "APPROVED" };
        if (url.pathname === "/api/search-groups") throw new Error("Refresh failed");
    });
    const choices = [new ElementStub(), new ElementStub()];
    app.element("searchGroupsList").querySelectorAll = () => choices;
    await clickButton(app, "rejoin-request-action", {
        groupId: "17", requestId: "30", rejoinRequestAction: "approve"
    });
    assert.ok(choices.every((choice) => choice.disabled));
    assert.match(app.element("toast").textContent, /Solicitud aprobada.*actualizar la lista/);
});
