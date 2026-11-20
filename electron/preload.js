/* Tells the reader it runs in the desktop app (native/native.js looks for window.gqElectron). */
const { contextBridge } = require("electron");
contextBridge.exposeInMainWorld("gqElectron", { platform: process.platform });
