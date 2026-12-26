const assert = require("node:assert/strict");
const test = require("node:test");
const { openApp, deferredResponse, afterAsyncEvents } = require("./app-harness.cjs");

const cards = [
    { id: 7, name: "Luna", type: "Dog", race: "Beagle", status: "ACTIVE", statusLabel: "Live", neighborhood: "Centro" },
    { id: 8, name: "Max", type: "Dog", status: "LOST" }
];
const week = { 7: [{ dayOfWeek: "MONDAY", date: "2026-01-05", distanceKm: 1.2 }] };

test("cards render before one weekly request for the page finishes", async () => {
    const pending = deferredResponse();
    const paths = [];
    const app = await openApp(url => {
        if (!url.pathname.startsWith("/api/pets")) return;
        paths.push(url.pathname + url.search);
        if (url.pathname === "/api/pets") return cards;
        return pending.promise;
    });
    await app.run("loadPets()");
    app.run("renderPets()");
    assert.deepEqual(paths, ["/api/pets?view=compact", "/api/pets/walk-distance/week"]);
    assert.match(app.element("petsList").innerHTML, /Luna.*Live.*Beagle.*Centro.*Cargando.*Max/s);
    assert.match(app.element("#petShareForm select[name=petId]").innerHTML, /value="7">Luna/);
    pending.resolve(week);
    await afterAsyncEvents();
    assert.match(app.element("petsList").innerHTML, /Lunes.*Max.*Sin datos/s);
});

test("a late weekly response cannot overwrite a newer empty list", async () => {
    const pending = deferredResponse();
    let count = 0;
    const app = await openApp(url => {
        if (url.pathname === "/api/pets") return count++ ? [] : cards;
        if (url.pathname === "/api/pets/walk-distance/week") return pending.promise;
    });
    await app.run("loadPets()");
    await app.run("loadPets()");
    pending.resolve(week);
    await afterAsyncEvents();
    assert.equal(app.run("Object.keys(state.petWalkDistancesByPetId).length"), 0);
});

test("signing out clears the group draft and invalidates pending weekly distances", async () => {
    const pending = deferredResponse();
    const app = await openApp(url => {
        if (url.pathname === "/api/pets") return cards;
        if (url.pathname === "/api/pets/walk-distance/week") return pending.promise;
    });
    await app.run('setToken("owner"); loadPets()');
    app.element("searchGroupForm").fields = { groupName: "Private draft" };
    assert.equal(app.run("state.petWalkDistancesByPetId"), null);
    app.run('logout(); setToken("owner")');
    pending.resolve(week);
    await afterAsyncEvents();
    assert.equal(app.run("Object.keys(state.petWalkDistancesByPetId).length"), 0);
    assert.equal(app.element("petsList").innerHTML, "");
    assert.deepEqual(app.element("searchGroupForm").fields, {});
    assert.doesNotMatch(app.element("#searchGroupForm select[name=petId]").innerHTML, /Luna/);
});
