const assert = require("node:assert/strict");
const test = require("node:test");
const { openApp, deferredResponse } = require("./app-harness.cjs");

const start = Date.parse("2026-06-10T12:00:00Z");
const pet = {
    name: "Luna",
    lastLocation: { latitude: 4.71, longitude: -74.07, timestamp: new Date(start).toISOString() },
    expiresAt: new Date(start + 60000).toISOString()
};

async function openWalk(loadPet) {
    const app = await openApp((url) => {
        if (url.pathname === "/api/walk-requests/1/pet") return loadPet();
        if (url.pathname.endsWith("/messages")) return [];
        if (["/api/walk-requests/1", "/api/walk-requests/2"].includes(url.pathname)) {
            return {
                id: Number(url.pathname.split("/").at(-1)), petId: 7, walkerProfileId: 12,
                status: "IN_PROGRESS", ownerConfirmedAt: new Date(start).toISOString()
            };
        }
    });
    app.run(`state.token = "walker"; state.me = { id: 8, role: "WALKER", walkerProfileId: 12 };
        Date.now = () => ${start};`);
    await app.run("selectRequest(1)");
    assert.equal(app.element("walkPetPanel").hidden, false);
    return app;
}

for (const change of ["request", "session"]) {
    test(`a late collar response cannot render after a ${change} change`, async () => {
        const deferred = deferredResponse();
        const app = await openWalk(() => deferred.promise);
        const load = app.element("loadWalkPetBtn").listeners.get("click")();
        if (change === "request") await app.run("selectRequest(2)");
        else app.run('setToken("another-session")');

        deferred.resolve(pet);
        await load;
        assert.equal(app.element("walkPetDetail").innerHTML, "");
    });
}

test("the walk panel clears the collar position at expiry and stays closed on refresh", async () => {
    const app = await openWalk(() => pet);
    await app.element("loadWalkPetBtn").listeners.get("click")();
    assert.match(app.element("walkPetDetail").innerHTML, /4\.71000, -74\.07000/);
    const [expiry] = app.timeouts.values();
    assert.equal(expiry.delay, 60000);

    app.run(`Date.now = () => ${start + 60000}`);
    expiry.callback();
    assert.equal(app.element("walkPetDetail").innerHTML, "");
    assert.equal(app.element("walkPetPanel").hidden, true);
    await app.run("refreshSelectedRequestMessages()");
    assert.equal(app.element("walkPetPanel").hidden, true);
});
