// WS Soluções — interações do site
(function () {
  "use strict";

  var WHATSAPP = "5588994377744";

  // Menu mobile
  var menuBotao = document.getElementById("menuBotao");
  var menu = document.getElementById("menuPrincipal");

  if (menuBotao && menu) {
    menuBotao.addEventListener("click", function () {
      var aberto = menu.classList.toggle("aberto");
      menuBotao.setAttribute("aria-expanded", aberto ? "true" : "false");
      menuBotao.setAttribute("aria-label", aberto ? "Fechar menu" : "Abrir menu");
    });

    menu.addEventListener("click", function (evento) {
      if (evento.target.closest("a")) {
        menu.classList.remove("aberto");
        menuBotao.setAttribute("aria-expanded", "false");
        menuBotao.setAttribute("aria-label", "Abrir menu");
      }
    });
  }

  // Pré-seleciona o serviço ao clicar em "Pedir orçamento" nos cartões
  var selectServico = document.getElementById("servico");
  document.querySelectorAll("[data-servico]").forEach(function (link) {
    link.addEventListener("click", function () {
      if (!selectServico) return;
      var valor = link.getAttribute("data-servico");
      for (var i = 0; i < selectServico.options.length; i++) {
        if (selectServico.options[i].text === valor) {
          selectServico.selectedIndex = i;
          break;
        }
      }
    });
  });

  // Formulário de orçamento -> mensagem no WhatsApp
  var form = document.getElementById("formOrcamento");
  var erro = document.getElementById("formErro");

  if (form) {
    form.addEventListener("submit", function (evento) {
      evento.preventDefault();

      var nome = document.getElementById("nome").value.trim();
      var servico = selectServico ? selectServico.value : "";
      var descricao = document.getElementById("descricao").value.trim();

      var faltando = [];
      if (!nome) faltando.push("seu nome");
      if (!servico) faltando.push("o serviço");
      if (!descricao) faltando.push("a descrição do que você precisa");

      if (faltando.length) {
        erro.textContent = "Falta preencher: " + faltando.join(", ") + ".";
        erro.hidden = false;
        return;
      }
      erro.hidden = true;

      var mensagem =
        "Olá, Wellington. Quero um orçamento da WS Soluções.\n\n" +
        "Nome: " + nome + "\n" +
        "Serviço: " + servico + "\n" +
        "Descrição: " + descricao;

      var url = "https://wa.me/" + WHATSAPP + "?text=" + encodeURIComponent(mensagem);
      window.open(url, "_blank", "noopener");
    });
  }

  // Ano atual no rodapé
  var ano = document.getElementById("anoAtual");
  if (ano) {
    ano.textContent = String(new Date().getFullYear());
  }
})();
