!macro customInstall
  SetShellVarContext current
  ClearErrors
  CreateDirectory "$DOCUMENTS\pathless"
  ${If} ${Errors}
    MessageBox MB_OK|MB_ICONEXCLAMATION "Could not create the Pathless practice folder in Documents. Open Pathless Agent after installation to retry."
  ${EndIf}
!macroend
