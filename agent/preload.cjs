const { contextBridge, ipcRenderer } = require('electron')

contextBridge.exposeInMainWorld('desktop', {
  state: () => ipcRenderer.invoke('task:state'),
  preview: name => ipcRenderer.invoke('task:preview', name),
  theme: () => ipcRenderer.invoke('desktop:theme'),
  onTheme: listener => ipcRenderer.on('desktop:theme', (_event, dark) => listener(dark)),
  onChange: listener => ipcRenderer.on('task:changed', (_event, state) => listener(state)),
  onFeedback: listener => ipcRenderer.on('task:feedback', (_event, result) => listener(result)),
  action: (action, name) => ipcRenderer.invoke('task:action', action, name),
  evidence: (token, text) => ipcRenderer.send('task:evidence', token, text),
  decide: accepted => ipcRenderer.send('task:decision', accepted),
})
