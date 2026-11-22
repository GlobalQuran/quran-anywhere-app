/* Tells the reader it runs in the desktop app (native/native.js looks for window.gqElectron) and hands it the sign-in calls
 * that electron/auth.js answers in the main process. The device token never reaches the page; only short access tokens do. */
const { contextBridge, ipcRenderer } = require("electron");
contextBridge.exposeInMainWorld("gqElectron", {
  platform: process.platform,
  ota: { ready: (version) => ipcRenderer.send("gq:ota:ready", String(version || "")) },
  auth: {
    access: () => ipcRenderer.invoke("gq:auth:access"),
    user: () => ipcRenderer.invoke("gq:auth:user"),
    signIn: (provider) => ipcRenderer.invoke("gq:auth:signIn", provider),
    signOut: () => ipcRenderer.invoke("gq:auth:signOut"),
  },
});
