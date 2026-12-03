const { contextBridge, ipcRenderer } = require('electron')

contextBridge.exposeInMainWorld('desktop', {
  state: () => ipcRenderer.invoke('task:state'),
  onChange: listener => ipcRenderer.on('task:changed', (_event, state) => listener(state)),
  onFeedback: listener => ipcRenderer.on('task:feedback', (_event, result) => listener(result)),
  action: (action, name) => ipcRenderer.invoke('task:action', action, name),
  decide: accepted => ipcRenderer.send('task:decision', accepted),
})
