<!DOCTYPE html>
<html lang="${.lang}">
<head>
  <#include "libs/head.ftl">  <meta charset="utf-8">
  <meta http-equiv="X-UA-Compatible" content="IE=edge">
  <title>${config.name!""} | <@message "update-password"/></title>
  <!-- Tell the browser to be responsive to screen width -->
  <meta name="viewport" content="width=device-width, initial-scale=1">
</head>
<body id="reset-password-page" class="hold-transition login-page">
<div class="login-box">
  <div class="login-logo">
    <a href="${contextPath}/"><b>${config.name!""}</b></a>
  </div>
  <!-- /.login-logo -->
  <div class="card">
    <div class="card-body login-card-body">

      <#if key??>
        <p class="login-box-msg"><@message "update-password"/></p>

        <div id="alertPasswordMissing" class="alert alert-danger d-none">
          <small><@message "password-missing"/></small>
        </div>

        <div id="alertPasswordTooShort" class="alert alert-danger d-none">
          <small><@message "password-too-short"/></small>
        </div>

        <div id="alertPasswordNoMatch" class="alert alert-danger d-none">
          <small><@message "password-no-match"/></small>
        </div>

        <div id="alertFailure" class="alert alert-danger d-none">
          <small><@message "reset-password-failed"/></small>
        </div>

        <form id="form" method="post">
          <div class="input-group mb-3">
            <input name="password" type="password" autocomplete="new-password" class="form-control" placeholder="${messageAttr("new-password")}">
            <span class="input-group-text"><i class="fa-solid fa-lock"></i></span>
          </div>
          <div class="input-group mb-3">
            <input name="password2" type="password" autocomplete="new-password" class="form-control" placeholder="${messageAttr("repeat-new-password")}">
            <span class="input-group-text"><i class="fa-solid fa-lock"></i></span>
          </div>
          <input name="key" type="hidden" value="${key}">
          <div class="row">
            <div class="col-8">

            </div>
            <!-- /.col -->
            <div class="col-4">
              <button type="submit" class="btn btn-primary w-100"><@message "update"/></button>
            </div>
            <!-- /.col -->
          </div>
        </form>

        <div id="resetSuccess" class="d-none">
          <div class="alert alert-success">
            <small><@message "update-password-success"/></small>
          </div>
          <a href="${contextPath}/signin" class="btn btn-primary w-100"><@message "sign-in"/></a>
        </div>
      <#else>
        <div id="alertFailure" class="alert alert-danger">
          <small><@message "reset-key-missing"/></small>
        </div>
      </#if>

    </div>
    <!-- /.login-card-body -->
  </div>
</div>
<!-- /.login-box -->

<#include "libs/scripts.ftl">

<script>
  // password rejected by the server: tell why, instead of the invalid reset key message
  const errorMessages = {
    'server.error.password.not-changed': "${messageJs("server.error.password.not-changed")}",
    'server.error.password.too-weak': "${messageJs("server.error.password.too-weak")}"
  };
  const failureMessage = "${messageJs("reset-password-failed")}";

  $("#form").on("submit", function () {
    $(".alert-danger").addClass("d-none");
  });
  agatejs.resetPassword("#form", function (errorKey, responseData) {
    var alertId = "#alert" + errorKey;
    if (errorKey === "Failure") {
      var template = responseData && responseData.messageTemplate;
      $(alertId + " > small").text(errorMessages[template] || failureMessage);
    }
    $(alertId).removeClass("d-none");
  }, function () {
    $("#form, .login-box-msg").addClass("d-none");
    $("#resetSuccess").removeClass("d-none");
  });
</script>

</body>
</html>
