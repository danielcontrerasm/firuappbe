const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const vm = require("node:vm");

const appPath = resolve(__dirname, "../../main/resources/static/app.js");
const appSource = readFileSync(appPath, "utf8");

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

    set textContent(value) {
        this.innerHTML = value;
    }

    get textContent() {
        return this.markup;
    }

    appendChild(child) {
        this.children ??= [];
        this.children.push(child);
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

    reset() {
        this.fields = {};
    }

    setAttribute() {}
}

async function openApp(handleRequest) {
    const elements = new Map();
    const pollers = [];
    const timeouts = new Map();
    let timerId = 0;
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
            querySelectorAll: () => [],
            createDocumentFragment: () => new ElementStub(),
            createElement: () => new ElementStub()
        },
        localStorage: { getItem: () => null, setItem: () => {}, removeItem: () => {} },
        setInterval: (callback) => pollers.push(callback),
        setTimeout: (callback, delay) => {
            timeouts.set(++timerId, { callback, delay });
            return timerId;
        },
        clearTimeout: (id) => timeouts.delete(id),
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
    return { element, pollers, timeouts, run };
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

module.exports = { ElementStub, openApp, afterAsyncEvents, deferredResponse };
