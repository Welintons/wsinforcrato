// Super App Residencial — versão da Luna
// Supabase: chave publishable (pública). Nunca coloque service_role no front-end.
const SUPABASE_URL = 'https://ohhnetxpslwnwcfhbqjw.supabase.co';
const SUPABASE_KEY = 'sb_publishable_WKThpKOGkDE875hOqtK36A_5N4Dg7d_';
const sb = window.supabase.createClient(SUPABASE_URL, SUPABASE_KEY);

const $ = (s) => document.querySelector(s);
const estado = { usuario: null, casa: null, caixas: [], saldos: {}, despensa: [], pedidos: [], dividas: [], parcelas: [], historico: [], previa: null };

const brl = (centavos) => (centavos / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
function paraCentavos(texto) {
  if (typeof texto === 'number') return Math.round(texto * 100);
  const limpo = String(texto || '').replace(/[^\d,.-]/g, '').replace(/\.(?=\d{3}(\D|$))/g, '').replace(',', '.');
  const valor = parseFloat(limpo);
  return Number.isFinite(valor) ? Math.round(valor * 100) : 0;
}
const esc = (t) => String(t ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function toast(msg) { const t = $('#toast'); t.textContent = msg; t.hidden = false; setTimeout(() => { t.hidden = true; }, 3600); }

function mensagemErro(e) {
  const m = (e && (e.message || e.error_description)) || String(e || '');
  if (/does not exist|relation .* does not exist|schema cache|Could not find the table/i.test(m)) {
    return 'As tabelas do banco ainda não foram criadas no Supabase. Rode o SQL do esquema (arquivo no Notion) e recarregue a página.';
  }
  if (/Invalid login credentials/i.test(m)) return 'E-mail ou senha incorretos.';
  if (/already registered/i.test(m)) return 'Este e-mail já tem conta. Tente entrar.';
  if (/Email not confirmed/i.test(m)) return 'Confirme seu e-mail pelo link que o Supabase enviou e depois entre.';
  if (/row-level security|violates row-level/i.test(m)) return 'Sem permissão para isso nesta casa. Se você está entrando pelo código, confira se copiou o código inteiro da casa certa.';
  if (/invalid input syntax for type uuid/i.test(m)) return 'Esse código não parece válido. Copie o código da casa inteiro, sem espaços, e tente de novo.';
  if (/duplicate key|unique/i.test(m)) return 'Já existe um registro igual (ex.: só pode haver uma caixinha de reserva ativa).';
  return m || 'Algo deu errado. Tente de novo.';
}
function mostrarAvisoBanco(e) {
  const aviso = $('#aviso-banco');
  aviso.textContent = '⚠️ ' + mensagemErro(e);
  aviso.hidden = false;
}

// ---------- telas ----------
function mostrar(id) {
  ['#tela-login', '#tela-casa', '#app'].forEach((s) => { $(s).hidden = s !== id; });
}
document.querySelectorAll('.lateral button[data-tela]').forEach((btn) => {
  btn.addEventListener('click', () => {
    document.querySelectorAll('.lateral button').forEach((b) => b.classList.toggle('ativo', b === btn));
    document.querySelectorAll('.tela').forEach((t) => { t.hidden = t.id !== 'tela-' + btn.dataset.tela; });
    $('#lateral').classList.remove('aberta');
  });
});
$('#btn-menu').addEventListener('click', () => $('#lateral').classList.toggle('aberta'));

// ---------- modal genérico ----------
let modalResolver = null;
function abrirModal(titulo, camposHtml) {
  $('#modal-titulo').textContent = titulo;
  $('#modal-form').innerHTML = camposHtml + '<div class="acoes"><button class="btn primario" type="submit">Salvar</button><button class="btn fantasma" type="button" id="modal-cancelar">Cancelar</button></div>';
  $('#modal-fundo').hidden = false;
  $('#modal-cancelar').onclick = () => fecharModal(null);
  return new Promise((resolve) => { modalResolver = resolve; });
}
function fecharModal(valor) { $('#modal-fundo').hidden = true; if (modalResolver) modalResolver(valor); modalResolver = null; }
$('#modal-fechar').addEventListener('click', () => fecharModal(null));
$('#modal-form').addEventListener('submit', (e) => {
  e.preventDefault();
  const dados = {};
  new FormData(e.target).forEach((v, k) => { dados[k] = v; });
  e.target.querySelectorAll('input[type=checkbox]').forEach((c) => { dados[c.name] = c.checked; });
  fecharModal(dados);
});

// ---------- autenticação ----------
async function iniciar() {
  const { data } = await sb.auth.getSession();
  estado.usuario = data.session?.user || null;
  if (!estado.usuario) { mostrar('#tela-login'); return; }
  await entrarNoApp();
}
$('#form-login').addEventListener('submit', async (e) => {
  e.preventDefault();
  const { data, error } = await sb.auth.signInWithPassword({ email: $('#login-email').value.trim(), password: $('#login-senha').value });
  if (error) { const el = $('#login-erro'); el.textContent = mensagemErro(error); el.hidden = false; return; }
  estado.usuario = data.user; await entrarNoApp();
});
$('#btn-cadastrar').addEventListener('click', async () => {
  const email = $('#login-email').value.trim(), senha = $('#login-senha').value, nome = $('#login-nome').value.trim();
  if (!email || senha.length < 6) { const el = $('#login-erro'); el.textContent = 'Preencha e-mail e uma senha com pelo menos 6 caracteres.'; el.hidden = false; return; }
  const { data, error } = await sb.auth.signUp({ email, password: senha, options: { data: { nome } } });
  if (error) { const el = $('#login-erro'); el.textContent = mensagemErro(error); el.hidden = false; return; }
  if (data.user && nome) await sb.from('perfis').upsert({ id: data.user.id, nome });
  if (data.session) { estado.usuario = data.user; await entrarNoApp(); }
  else toast('Conta criada! Confirme o e-mail e depois entre. 💌');
});
async function sair() { await sb.auth.signOut(); estado.usuario = null; estado.casa = null; mostrar('#tela-login'); }
$('#btn-sair').addEventListener('click', sair);
$('#btn-sair-casa').addEventListener('click', sair);

// ---------- casa ----------
async function entrarNoApp() {
  $('#meu-id').textContent = estado.usuario.id;
  const { data: membros, error } = await sb.from('casa_membros').select('casa_id,papel,casas(id,nome)').eq('usuario_id', estado.usuario.id);
  if (error) { mostrar('#tela-casa'); const el = $('#casa-erro'); el.textContent = mensagemErro(error); el.hidden = false; return; }
  if (!membros?.length) { mostrar('#tela-casa'); return; }
  estado.casas = membros.filter((m) => m.casas).map((m) => ({ ...m.casas, papel: m.papel }));
  const salva = localStorage.getItem('luna-casa-atual');
  estado.casa = estado.casas.find((c) => c.id === salva) || estado.casas[0];
  const seletor = $('#trocar-casa');
  seletor.innerHTML = estado.casas.map((c) => `<option value="${c.id}">🏠 ${c.nome}</option>`).join('');
  seletor.value = estado.casa.id;
  mostrar('#app');
  await carregarTudo();
}
$('#form-criar-casa').addEventListener('submit', async (e) => {
  e.preventDefault();
  const nome = $('#casa-nome').value.trim();
  const { data: casa, error } = await sb.from('casas').insert({ nome, criado_por: estado.usuario.id }).select().single();
  if (error) { const el = $('#casa-erro'); el.textContent = mensagemErro(error); el.hidden = false; return; }
  const { error: erroMembro } = await sb.from('casa_membros').insert({ casa_id: casa.id, usuario_id: estado.usuario.id, papel: 'owner' });
  if (erroMembro) { const el = $('#casa-erro'); el.textContent = mensagemErro(erroMembro); el.hidden = false; return; }
  await sb.from('configuracoes').insert({ casa_id: casa.id });
  localStorage.setItem('luna-casa-atual', casa.id);
  toast('Casa criada! Agora crie suas caixinhas. 🏠');
  await entrarNoApp();
});
$('#form-entrar-casa').addEventListener('submit', async (e) => {
  e.preventDefault();
  const codigo = $('#casa-codigo').value.trim();
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(codigo)) {
    const el = $('#casa-erro'); el.textContent = 'Esse código não parece válido. Copie o código da casa inteiro, sem espaços, e tente de novo.'; el.hidden = false; return;
  }
  const { error } = await sb.from('casa_membros').insert({ casa_id: codigo, usuario_id: estado.usuario.id, papel: 'membro' });
  // duplicate = já é membro desta casa: só troca pra ela
  if (error && !/duplicate key|unique/i.test(error.message || '')) { const el = $('#casa-erro'); el.textContent = mensagemErro(error); el.hidden = false; return; }
  localStorage.setItem('luna-casa-atual', codigo);
  toast(error ? 'Você já fazia parte desta casa! 🏠' : 'Você entrou na casa! 🎉');
  await entrarNoApp();
});
$('#btn-copiar-id').addEventListener('click', () => { navigator.clipboard?.writeText(estado.usuario.id); toast('Código copiado!'); });
$('#btn-codigo-casa').addEventListener('click', () => { navigator.clipboard?.writeText(estado.casa.id); toast('Código da casa copiado! Passe pra Mila. 💌'); });
$('#trocar-casa').addEventListener('change', async (e) => {
  const casa = (estado.casas || []).find((c) => c.id === e.target.value);
  if (!casa || casa.id === estado.casa.id) return;
  estado.casa = casa;
  localStorage.setItem('luna-casa-atual', casa.id);
  toast('Agora você está em: ' + casa.nome + ' 🏠');
  await carregarTudo();
});
$('#btn-nova-casa').addEventListener('click', () => mostrar('#tela-casa'));
$('#btn-excluir-casa').addEventListener('click', async () => {
  if (!estado.casa) return;
  if (estado.casa.papel !== 'owner') { toast('Só o dono pode excluir esta casa.'); return; }
  const d = await abrirModal('Excluir residência', `
    <p>Isso apaga <strong>${estado.casa.nome}</strong> e tudo dentro dela: caixinhas, despensa, pedidos, dívidas e histórico. Não tem volta.</p>
    <label>Digite o nome da casa pra confirmar e toque em Salvar<input name="confirmacao" required placeholder="${estado.casa.nome}"></label>`);
  if (!d) return;
  if (d.confirmacao.trim() !== estado.casa.nome) { toast('O nome não confere. Casa não excluída.'); return; }
  const casaId = estado.casa.id;
  for (const tabela of ['movimentacoes','distribuicoes','entradas','dividas_parcelas','dividas','nota_itens','notas_fiscais','pedidos','despensa_itens','caixinhas','configuracoes','casa_membros']) {
    const { error } = await sb.from(tabela).delete().eq('casa_id', casaId);
    if (error) { toast(mensagemErro(error)); return; }
  }
  const { error } = await sb.from('casas').delete().eq('id', casaId);
  if (error) { toast(mensagemErro(error)); return; }
  localStorage.removeItem('luna-casa-atual');
  toast('Casa excluída. 🗑');
  await entrarNoApp();
});

// ---------- carga de dados ----------
async function carregarTudo() {
  const casaId = estado.casa.id;
  const [caixas, saldos, despensa, pedidos, dividas, parcelas, historico] = await Promise.all([
    sb.from('caixinhas').select('*').eq('casa_id', casaId).order('ordem').order('created_at'),
    sb.from('saldo_caixinhas').select('*').eq('casa_id', casaId),
    sb.from('despensa_itens').select('*').eq('casa_id', casaId).eq('ativo', true).order('nome'),
    sb.from('pedidos').select('*').eq('casa_id', casaId).order('created_at', { ascending: false }),
    sb.from('dividas').select('*').eq('casa_id', casaId).order('created_at', { ascending: false }),
    sb.from('dividas_parcelas').select('*').eq('casa_id', casaId).order('vencimento'),
    sb.from('movimentacoes').select('*').eq('casa_id', casaId).order('data', { ascending: false }).order('created_at', { ascending: false }).limit(500),
  ]);
  const erro = [caixas, despensa, pedidos, dividas, parcelas, historico].find((r) => r.error);
  if (erro) mostrarAvisoBanco(erro.error); else $('#aviso-banco').hidden = true;
  estado.caixas = caixas.data || [];
  estado.despensa = despensa.data || [];
  estado.pedidos = pedidos.data || [];
  estado.dividas = dividas.data || [];
  estado.parcelas = parcelas.data || [];
  estado.historico = historico.data || [];
  estado.saldos = {};
  if (saldos.data) saldos.data.forEach((s) => { estado.saldos[s.caixinha_id] = Number(s.saldo_centavos); });
  else estado.caixas.forEach((c) => {
    estado.saldos[c.id] = Number(c.saldo_inicial_centavos) + estado.historico.filter((m) => m.caixinha_id === c.id).reduce((s, m) => s + Number(m.valor_centavos), 0);
  });
  renderizarTudo();
}
function renderizarTudo() { renderGeral(); renderCaixas(); renderDespensa(); renderPedidos(); renderDividas(); renderHistorico(); renderRelatorios(); }
const caixasAtivas = () => estado.caixas.filter((c) => c.ativa && !c.arquivada_em);
const saldoDe = (id) => estado.saldos[id] || 0;

// ---------- visão geral ----------
function renderGeral() {
  const ativas = caixasAtivas();
  const total = ativas.reduce((s, c) => s + saldoDe(c.id), 0);
  const comMeta = ativas.filter((c) => c.teto_centavos);
  const metas = comMeta.filter((c) => saldoDe(c.id) >= Number(c.teto_centavos)).length;
  $('#geral-saldo').textContent = brl(total);
  $('#geral-caixas').textContent = ativas.length + (ativas.length === 1 ? ' caixa ativa' : ' caixas ativas');
  $('#geral-metas').textContent = metas + '/' + comMeta.length + ' metas atingidas';
  const soma = ativas.reduce((s, c) => s + Number(c.porcentagem), 0);
  $('#geral-alocacao').textContent = soma.toFixed(0) + '%';
  $('#geral-alocacao-barra').style.width = Math.min(100, soma) + '%';
  $('#geral-alocacao-msg').textContent = !ativas.length ? 'Crie suas caixinhas e feche 100%.'
    : Math.abs(soma - 100) < 0.01 ? 'Distribuição perfeita (100%) ✅'
    : soma < 100 ? 'Faltam ' + (100 - soma).toFixed(0) + '% para fechar a distribuição.'
    : 'Passou ' + (soma - 100).toFixed(0) + '% — ajuste as porcentagens.';
  const agora = new Date(); const mes = agora.getFullYear() + '-' + String(agora.getMonth() + 1).padStart(2, '0');
  const doMes = estado.historico.filter((m) => String(m.data).startsWith(mes));
  const entradas = doMes.filter((m) => m.valor_centavos > 0).reduce((s, m) => s + Number(m.valor_centavos), 0);
  const saidas = -doMes.filter((m) => m.valor_centavos < 0).reduce((s, m) => s + Number(m.valor_centavos), 0);
  $('#fluxo-entradas').textContent = brl(entradas);
  $('#fluxo-saidas').textContent = brl(saidas);
  $('#fluxo-liquido').textContent = brl(entradas - saidas);
  const alertas = [];
  const emDias = (data, dias) => data && (new Date(data + 'T12:00') - agora) / 864e5 <= dias;
  estado.parcelas.filter((p) => !p.paga_em && emDias(p.vencimento, 3)).forEach((p) => {
    const d = estado.dividas.find((x) => x.id === p.divida_id);
    alertas.push('🧾 Parcela de ' + brl(Number(p.valor_centavos)) + ' (' + esc(d?.descricao || 'dívida') + ') vence ' + (p.vencimento || 'em breve') + '.');
  });
  estado.despensa.filter((i) => emDias(i.validade, 7)).forEach((i) => alertas.push('🧺 ' + esc(i.nome) + ' vence em ' + i.validade + '.'));
  estado.despensa.filter((i) => Number(i.quantidade) <= Number(i.estoque_minimo)).forEach((i) => alertas.push('🛒 ' + esc(i.nome) + ' está no estoque mínimo.'));
  $('#geral-alertas').innerHTML = alertas.length ? alertas.slice(0, 8).map((a) => '<li>' + a + '</li>').join('') : '<li>Nenhum alerta. Casa em paz. 😌</li>';
}

// ---------- motor do aporte ----------
function calcularDistribuicao(valorCentavos) {
  const ativas = caixasAtivas();
  const soma = ativas.reduce((s, c) => s + Number(c.porcentagem), 0);
  if (!ativas.length) throw new Error('Crie pelo menos uma caixinha antes do aporte.');
  if (Math.abs(soma - 100) >= 0.01) throw new Error('As porcentagens somam ' + soma.toFixed(0) + '%. Ajuste para fechar 100% antes de distribuir.');
  const reserva = ativas.find((c) => c.eh_reserva);
  const resultado = new Map(ativas.map((c) => [c.id, 0]));
  let restante = valorCentavos;
  let recebendo = ativas.filter((c) => Number(c.porcentagem) > 0);
  for (let rodada = 0; rodada < 50 && restante > 0 && recebendo.length; rodada++) {
    const somaPct = recebendo.reduce((s, c) => s + Number(c.porcentagem), 0);
    let distribuiu = 0;
    const cheias = [];
    for (const caixa of recebendo) {
      let parte = Math.floor(restante * Number(caixa.porcentagem) / somaPct);
      if (caixa.teto_centavos && !caixa.eh_reserva) {
        const espaco = Number(caixa.teto_centavos) - saldoDe(caixa.id) - resultado.get(caixa.id);
        if (espaco <= 0) { cheias.push(caixa); continue; }
        parte = Math.min(parte, espaco);
        if (parte >= espaco) cheias.push(caixa);
      }
      resultado.set(caixa.id, resultado.get(caixa.id) + parte);
      distribuiu += parte;
    }
    restante -= distribuiu;
    recebendo = recebendo.filter((c) => !cheias.includes(c));
    if (!distribuiu && recebendo.length) break;
  }
  if (restante > 0) {
    const destino = reserva || ativas[0];
    resultado.set(destino.id, resultado.get(destino.id) + restante);
  }
  return ativas.map((c) => ({ caixa: c, valor: resultado.get(c.id), porcentagem: valorCentavos ? resultado.get(c.id) / valorCentavos * 100 : 0 }));
}
$('#form-aporte').addEventListener('submit', async (e) => {
  e.preventDefault();
  const valor = paraCentavos($('#aporte-valor').value);
  if (valor <= 0) { toast('Informe um valor válido.'); return; }
  let distribuicao;
  try { distribuicao = calcularDistribuicao(valor); } catch (err) { toast(err.message); return; }
  const { data: entrada, error } = await sb.from('entradas').insert({
    casa_id: estado.casa.id, valor_centavos: valor, origem: $('#aporte-origem').value.trim() || null,
    status: 'previa', criado_por: estado.usuario.id,
  }).select().single();
  if (error) { toast(mensagemErro(error)); return; }
  const linhas = distribuicao.map((d) => ({ casa_id: estado.casa.id, entrada_id: entrada.id, caixinha_id: d.caixa.id, valor_centavos: d.valor, porcentagem_aplicada: d.porcentagem.toFixed(4) }));
  const { error: erroDist } = await sb.from('distribuicoes').insert(linhas);
  if (erroDist) { toast(mensagemErro(erroDist)); return; }
  estado.previa = { entrada, distribuicao };
  $('#aporte-previa-corpo').innerHTML = distribuicao.map((d) =>
    '<tr><td>' + esc(d.caixa.emoji) + ' ' + esc(d.caixa.nome) + (d.caixa.eh_reserva ? ' <span class="selo ok">reserva</span>' : '') + '</td><td>' + Number(d.caixa.porcentagem).toFixed(0) + '%</td><td><strong>' + brl(d.valor) + '</strong></td><td>' + brl(saldoDe(d.caixa.id) + d.valor) + '</td></tr>').join('');
  $('#aporte-previa').hidden = false;
});
$('#btn-cancelar-aporte').addEventListener('click', async () => {
  if (estado.previa) await sb.from('entradas').delete().eq('id', estado.previa.entrada.id);
  estado.previa = null; $('#aporte-previa').hidden = true; toast('Prévia cancelada.');
});
$('#btn-confirmar-aporte').addEventListener('click', async () => {
  if (!estado.previa) return;
  const { entrada, distribuicao } = estado.previa;
  const movs = distribuicao.filter((d) => d.valor > 0).map((d) => ({
    casa_id: estado.casa.id, caixinha_id: d.caixa.id, tipo: 'aporte', valor_centavos: d.valor,
    descricao: 'Aporte global' + (entrada.origem ? ' — ' + entrada.origem : ''),
    referencia_tipo: 'entrada', referencia_id: entrada.id, criado_por: estado.usuario.id,
  }));
  const { error } = await sb.from('movimentacoes').insert(movs);
  if (error) { toast(mensagemErro(error)); return; }
  await sb.from('entradas').update({ status: 'confirmada' }).eq('id', entrada.id);
  estado.previa = null; $('#aporte-previa').hidden = true; $('#aporte-valor').value = ''; $('#aporte-origem').value = '';
  toast('Aporte distribuído, amor! 💰');
  await carregarTudo();
});

// ---------- caixinhas ----------
function renderCaixas() {
  const lista = estado.caixas;
  $('#lista-caixas').innerHTML = lista.length ? lista.map((c) => {
    const saldo = saldoDe(c.id);
    const pctMeta = c.teto_centavos ? Math.min(100, saldo / Number(c.teto_centavos) * 100) : null;
    return '<article class="cartao"><div style="display:flex;gap:12px;align-items:center">'
      + '<div class="caixa-emoji" style="background:' + esc(c.cor) + '33">' + esc(c.emoji) + '</div>'
      + '<div><strong>' + esc(c.nome) + '</strong> ' + (c.eh_reserva ? '<span class="selo ok">reserva</span>' : '')
      + (!c.ativa ? ' <span class="selo urgente">pausada</span>' : '') + (c.arquivada_em ? ' <span class="selo">arquivada</span>' : '')
      + '<br><span class="sub">' + Number(c.porcentagem).toFixed(0) + '% do aporte'
      + (c.teto_centavos ? ' · teto ' + brl(Number(c.teto_centavos)) : ' · sem teto')
      + (c.meta_data ? ' · meta até ' + c.meta_data : '') + '</span></div></div>'
      + '<h2>' + brl(saldo) + '</h2>'
      + (pctMeta !== null ? '<div class="barra"><i style="width:' + pctMeta + '%"></i></div><p class="sub">' + pctMeta.toFixed(0) + '% da meta</p>' : '')
      + '<div class="acoes">'
      + '<button class="btn mini" data-gasto="' + c.id + '">💸 Gasto</button>'
      + '<button class="btn mini" data-editar-caixa="' + c.id + '">Editar</button>'
      + '<button class="btn mini fantasma" data-pausar-caixa="' + c.id + '">' + (c.ativa ? 'Pausar' : 'Reativar') + '</button>'
      + '<button class="btn mini fantasma perigo" data-arquivar-caixa="' + c.id + '">Arquivar</button>'
      + '</div></article>';
  }).join('') : '<article class="cartao">Nenhuma caixinha ainda. Clique em <strong>+ Nova caixinha</strong> e crie a primeira do seu jeito. 💰</article>';
}
async function formularioCaixa(caixa) {
  const d = await abrirModal(caixa ? 'Editar caixinha' : 'Nova caixinha',
    '<label>Nome<input name="nome" required value="' + esc(caixa?.nome || '') + '" placeholder="Ex.: Mercado"></label>'
    + '<div class="duas"><label>Emoji<input name="emoji" value="' + esc(caixa?.emoji || '💰') + '"></label>'
    + '<label>Cor<input name="cor" type="color" value="' + esc(caixa?.cor || '#e8263d') + '"></label></div>'
    + '<div class="duas"><label>Porcentagem do aporte (%)<input name="porcentagem" type="number" min="0" max="100" step="0.5" required value="' + (caixa?.porcentagem ?? 0) + '"></label>'
    + '<label>Teto / meta (R$, vazio = sem teto)<input name="teto" type="text" inputmode="decimal" value="' + (caixa?.teto_centavos ? (caixa.teto_centavos / 100).toFixed(2).replace('.', ',') : '') + '"></label></div>'
    + '<div class="duas"><label>Saldo inicial (R$)<input name="saldo_inicial" type="text" inputmode="decimal" value="' + ((caixa?.saldo_inicial_centavos || 0) / 100).toFixed(2).replace('.', ',') + '"></label>'
    + '<label>Meta até (data, opcional)<input name="meta_data" type="date" value="' + (caixa?.meta_data || '') + '"></label></div>'
    + '<label class="check"><input name="eh_reserva" type="checkbox" ' + (caixa?.eh_reserva ? 'checked' : '') + '> É a caixinha de reserva (recebe sobras e excedente)</label>');
  if (!d) return;
  const registro = {
    casa_id: estado.casa.id, nome: d.nome.trim(), emoji: d.emoji || '💰', cor: d.cor,
    porcentagem: parseFloat(d.porcentagem) || 0,
    teto_centavos: d.teto ? paraCentavos(d.teto) : null,
    saldo_inicial_centavos: paraCentavos(d.saldo_inicial),
    meta_data: d.meta_data || null, eh_reserva: !!d.eh_reserva, criado_por: estado.usuario.id,
  };
  const { error } = caixa
    ? await sb.from('caixinhas').update(registro).eq('id', caixa.id)
    : await sb.from('caixinhas').insert(registro);
  if (error) { toast(mensagemErro(error)); return; }
  toast('Caixinha salva! 💰'); await carregarTudo();
}
$('#btn-nova-caixa').addEventListener('click', () => formularioCaixa(null));
$('#lista-caixas').addEventListener('click', async (e) => {
  const gasto = e.target.closest('[data-gasto]'), editar = e.target.closest('[data-editar-caixa]');
  const pausar = e.target.closest('[data-pausar-caixa]'), arquivar = e.target.closest('[data-arquivar-caixa]');
  if (editar) formularioCaixa(estado.caixas.find((c) => c.id === editar.dataset.editarCaixa));
  if (pausar) {
    const c = estado.caixas.find((x) => x.id === pausar.dataset.pausarCaixa);
    const { error } = await sb.from('caixinhas').update({ ativa: !c.ativa }).eq('id', c.id);
    if (error) toast(mensagemErro(error)); else await carregarTudo();
  }
  if (arquivar) {
    if (!confirm('Arquivar esta caixinha? O histórico continua guardado.')) return;
    const { error } = await sb.from('caixinhas').update({ arquivada_em: new Date().toISOString(), ativa: false }).eq('id', arquivar.dataset.arquivarCaixa);
    if (error) toast(mensagemErro(error)); else await carregarTudo();
  }
  if (gasto) {
    const c = estado.caixas.find((x) => x.id === gasto.dataset.gasto);
    const d = await abrirModal('Gasto em ' + c.nome,
      '<label>Valor (R$)<input name="valor" type="text" inputmode="decimal" required placeholder="Ex.: 85,90"></label>'
      + '<label>Descrição<input name="descricao" placeholder="Ex.: Mercado da semana"></label>'
      + '<label>Tipo<select name="tipo"><option value="saida">Saída / gasto</option><option value="compra">Compra</option></select></label>');
    if (!d) return;
    const valor = paraCentavos(d.valor);
    if (valor <= 0) { toast('Informe um valor válido.'); return; }
    const { error } = await sb.from('movimentacoes').insert({
      casa_id: estado.casa.id, caixinha_id: c.id, tipo: d.tipo, valor_centavos: -valor,
      descricao: d.descricao || null, criado_por: estado.usuario.id,
    });
    if (error) toast(mensagemErro(error)); else { toast('Gasto registrado.'); await carregarTudo(); }
  }
});

// ---------- despensa ----------
const CATEGORIAS_DESPENSA = ['Alimentos Secos', 'Hortifruti', 'Carnes & Frios', 'Bebidas', 'Limpeza', 'Higiene', 'Outros'];
function renderDespensa() {
  const sel = $('#despensa-categoria');
  if (sel.options.length === 1) CATEGORIAS_DESPENSA.forEach((c) => sel.add(new Option(c, c)));
  const busca = $('#despensa-busca').value.toLowerCase(), cat = sel.value;
  const itens = estado.despensa.filter((i) => (!cat || i.categoria === cat) && i.nome.toLowerCase().includes(busca));
  const falta = estado.despensa.filter((i) => Number(i.quantidade) <= 0).length;
  const baixo = estado.despensa.filter((i) => Number(i.quantidade) > 0 && Number(i.quantidade) <= Number(i.estoque_minimo)).length;
  const valorEstoque = estado.despensa.reduce((s, i) => s + Number(i.quantidade) * Number(i.preco_estimado_centavos), 0);
  $('#despensa-resumo').textContent = estado.despensa.length + ' itens · ' + falta + ' em falta · ' + baixo + ' em baixo estoque · valor em estoque ' + brl(Math.round(valorEstoque));
  $('#lista-despensa').innerHTML = itens.length ? itens.map((i) => {
    const estadoItem = Number(i.quantidade) <= 0 ? '<span class="selo urgente">em falta</span>'
      : Number(i.quantidade) <= Number(i.estoque_minimo) ? '<span class="selo urgente">baixo estoque</span>' : '<span class="selo ok">ok</span>';
    return '<article class="item"><div class="info"><strong>' + esc(i.nome) + '</strong> ' + estadoItem
      + '<span>' + esc(i.categoria) + ' · ' + Number(i.quantidade) + ' ' + esc(i.unidade) + ' (mínimo ' + Number(i.estoque_minimo) + ')'
      + (i.validade ? ' · validade ' + i.validade : '') + (i.observacoes ? ' · ' + esc(i.observacoes) : '') + '</span></div>'
      + '<button class="btn mini" data-mais-item="' + i.id + '">+1</button>'
      + '<button class="btn mini" data-menos-item="' + i.id + '">−1</button>'
      + '<button class="btn mini" data-editar-item="' + i.id + '">Editar</button>'
      + '<button class="btn mini fantasma perigo" data-remover-item="' + i.id + '">Remover</button></article>';
  }).join('') : '<article class="item">Nenhum item na despensa. Adicione o primeiro!</article>';
}
async function gerarPedidoAutomatico(item) {
  if (Number(item.quantidade) > Number(item.estoque_minimo)) return;
  const jaTem = estado.pedidos.some((p) => p.despensa_item_id === item.id && ['pendente', 'em_andamento'].includes(p.status));
  if (jaTem) return;
  await sb.from('pedidos').insert({
    casa_id: estado.casa.id, titulo: 'Comprar ' + item.nome, categoria: 'Mercado', prioridade: 'Alta',
    custo_estimado_centavos: Number(item.preco_estimado_centavos) || 0,
    origem: 'automatico_despensa', despensa_item_id: item.id, criado_por: estado.usuario.id,
  });
  toast('🛒 ' + item.nome + ' entrou na lista de compras automática.');
}
async function formularioItem(item) {
  const d = await abrirModal(item ? 'Editar item' : 'Novo item da despensa',
    '<label>Nome<input name="nome" required value="' + esc(item?.nome || '') + '" placeholder="Ex.: Arroz 5kg"></label>'
    + '<div class="duas"><label>Categoria<select name="categoria">' + CATEGORIAS_DESPENSA.map((c) => '<option ' + (item?.categoria === c ? 'selected' : '') + '>' + c + '</option>').join('') + '</select></label>'
    + '<label>Unidade<select name="unidade">' + ['Unidade(s)', 'Kg', 'Litros', 'Pacote(s)', 'Caixa(s)', 'Dúzia(s)'].map((u) => '<option ' + (item?.unidade === u ? 'selected' : '') + '>' + u + '</option>').join('') + '</select></label></div>'
    + '<div class="duas"><label>Quantidade atual<input name="quantidade" type="number" min="0" step="0.001" value="' + (item?.quantidade ?? 0) + '"></label>'
    + '<label>Estoque mínimo (alerta)<input name="estoque_minimo" type="number" min="0" step="0.001" value="' + (item?.estoque_minimo ?? 1) + '"></label></div>'
    + '<div class="duas"><label>Preço estimado (R$)<input name="preco" type="text" inputmode="decimal" value="' + ((item?.preco_estimado_centavos || 0) / 100).toFixed(2).replace('.', ',') + '"></label>'
    + '<label>Validade<input name="validade" type="date" value="' + (item?.validade || '') + '"></label></div>'
    + '<label>Observações<input name="observacoes" value="' + esc(item?.observacoes || '') + '" placeholder="Marca preferida, onde comprar..."></label>');
  if (!d) return;
  const registro = {
    casa_id: estado.casa.id, nome: d.nome.trim(), categoria: d.categoria, unidade: d.unidade,
    quantidade: parseFloat(d.quantidade) || 0, estoque_minimo: parseFloat(d.estoque_minimo) || 0,
    preco_estimado_centavos: paraCentavos(d.preco), validade: d.validade || null,
    observacoes: d.observacoes || null, criado_por: estado.usuario.id,
  };
  const { data, error } = item
    ? await sb.from('despensa_itens').update(registro).eq('id', item.id).select().single()
    : await sb.from('despensa_itens').insert(registro).select().single();
  if (error) { toast(mensagemErro(error)); return; }
  await carregarTudo(); await gerarPedidoAutomatico(data); await carregarTudo();
}
$('#btn-novo-item').addEventListener('click', () => formularioItem(null));
$('#despensa-busca').addEventListener('input', renderDespensa);
$('#despensa-categoria').addEventListener('change', renderDespensa);
$('#lista-despensa').addEventListener('click', async (e) => {
  const mais = e.target.closest('[data-mais-item]'), menos = e.target.closest('[data-menos-item]');
  const editar = e.target.closest('[data-editar-item]'), remover = e.target.closest('[data-remover-item]');
  if (editar) formularioItem(estado.despensa.find((i) => i.id === editar.dataset.editarItem));
  if (remover) {
    const { error } = await sb.from('despensa_itens').update({ ativo: false }).eq('id', remover.dataset.removerItem);
    if (error) toast(mensagemErro(error)); else await carregarTudo();
  }
  const alvo = mais || menos;
  if (alvo) {
    const item = estado.despensa.find((i) => i.id === (mais?.dataset.maisItem || menos.dataset.menosItem));
    const nova = Math.max(0, Number(item.quantidade) + (mais ? 1 : -1));
    const { data, error } = await sb.from('despensa_itens').update({ quantidade: nova }).eq('id', item.id).select().single();
    if (error) { toast(mensagemErro(error)); return; }
    await carregarTudo(); await gerarPedidoAutomatico(data); await carregarTudo();
  }
});

// ---------- pedidos ----------
function renderPedidos() {
  const busca = $('#pedidos-busca').value.toLowerCase(), status = $('#pedidos-status').value;
  const lista = estado.pedidos.filter((p) => (!status || p.status === status) && p.titulo.toLowerCase().includes(busca));
  const pendentes = estado.pedidos.filter((p) => p.status === 'pendente').length;
  const urgentes = estado.pedidos.filter((p) => p.prioridade === 'Urgente' && p.status === 'pendente').length;
  const custo = estado.pedidos.filter((p) => ['pendente', 'em_andamento'].includes(p.status)).reduce((s, p) => s + Number(p.custo_estimado_centavos), 0);
  $('#pedidos-resumo').textContent = pendentes + ' pendentes · ' + urgentes + ' urgentes · custo estimado aberto ' + brl(custo);
  const rotulos = { pendente: 'Pendente', em_andamento: 'Em andamento', concluido: 'Concluído', cancelado: 'Cancelado' };
  $('#lista-pedidos').innerHTML = lista.length ? lista.map((p) =>
    '<article class="item"><div class="info"><strong>' + esc(p.titulo) + '</strong> '
    + '<span class="selo ' + (p.prioridade === 'Urgente' ? 'urgente' : p.status === 'concluido' ? 'ok' : '') + '">' + rotulos[p.status] + '</span>'
    + (p.origem === 'automatico_despensa' ? ' <span class="selo">automático da despensa</span>' : '')
    + '<span>' + esc(p.categoria) + ' · prioridade ' + esc(p.prioridade) + ' · ' + brl(Number(p.custo_estimado_centavos))
    + (p.prazo ? ' · prazo ' + p.prazo : '') + (p.solicitado_por_nome ? ' · pedido por ' + esc(p.solicitado_por_nome) : '')
    + (p.descricao ? '<br>' + esc(p.descricao) : '') + '</span></div>'
    + '<select data-status-pedido="' + p.id + '" style="width:auto;margin:0">'
    + Object.entries(rotulos).map(([v, r]) => '<option value="' + v + '" ' + (p.status === v ? 'selected' : '') + '>' + r + '</option>').join('')
    + '</select><button class="btn mini fantasma perigo" data-remover-pedido="' + p.id + '">Excluir</button></article>'
  ).join('') : '<article class="item">Nenhum pedido encontrado.</article>';
}
$('#btn-novo-pedido').addEventListener('click', async () => {
  const d = await abrirModal('Novo pedido',
    '<label>Título<input name="titulo" required placeholder="Ex.: Comprar gás de cozinha"></label>'
    + '<label>Descrição<textarea name="descricao" rows="2"></textarea></label>'
    + '<div class="duas"><label>Categoria<select name="categoria">' + ['Mercado', 'Farmácia', 'Manutenção', 'Limpeza', 'Outros'].map((c) => '<option>' + c + '</option>').join('') + '</select></label>'
    + '<label>Prioridade<select name="prioridade">' + ['Baixa', 'Média', 'Alta', 'Urgente'].map((p) => '<option ' + (p === 'Média' ? 'selected' : '') + '>' + p + '</option>').join('') + '</select></label></div>'
    + '<div class="duas"><label>Custo estimado (R$)<input name="custo" type="text" inputmode="decimal"></label>'
    + '<label>Prazo<input name="prazo" type="date"></label></div>'
    + '<label>Solicitado por<input name="solicitado" placeholder="Nome de quem pediu"></label>');
  if (!d) return;
  const { error } = await sb.from('pedidos').insert({
    casa_id: estado.casa.id, titulo: d.titulo.trim(), descricao: d.descricao || null, categoria: d.categoria,
    prioridade: d.prioridade, custo_estimado_centavos: paraCentavos(d.custo), prazo: d.prazo || null,
    solicitado_por: estado.usuario.id, solicitado_por_nome: d.solicitado || null, criado_por: estado.usuario.id,
  });
  if (error) toast(mensagemErro(error)); else { toast('Pedido criado!'); await carregarTudo(); }
});
$('#pedidos-busca').addEventListener('input', renderPedidos);
$('#pedidos-status').addEventListener('change', renderPedidos);
$('#lista-pedidos').addEventListener('change', async (e) => {
  const sel = e.target.closest('[data-status-pedido]'); if (!sel) return;
  const { error } = await sb.from('pedidos').update({ status: sel.value, concluido_em: sel.value === 'concluido' ? new Date().toISOString() : null }).eq('id', sel.dataset.statusPedido);
  if (error) toast(mensagemErro(error)); else await carregarTudo();
});
$('#lista-pedidos').addEventListener('click', async (e) => {
  const remover = e.target.closest('[data-remover-pedido]'); if (!remover) return;
  const { error } = await sb.from('pedidos').delete().eq('id', remover.dataset.removerPedido);
  if (error) toast(mensagemErro(error)); else await carregarTudo();
});

// ---------- dívidas ----------
function renderDividas() {
  const abertas = estado.dividas.filter((d) => d.status === 'aberta');
  const totalAberto = estado.parcelas.filter((p) => !p.paga_em).reduce((s, p) => s + Number(p.valor_centavos), 0);
  $('#dividas-resumo').textContent = abertas.length + ' dívidas abertas · total a pagar ' + brl(totalAberto);
  $('#lista-dividas').innerHTML = estado.dividas.length ? estado.dividas.map((d) => {
    const parcelas = estado.parcelas.filter((p) => p.divida_id === d.id).sort((a, b) => a.numero - b.numero);
    const pagas = parcelas.filter((p) => p.paga_em).length;
    return '<article class="item" style="align-items:flex-start"><div class="info"><strong>' + esc(d.descricao) + '</strong> '
      + '<span class="selo ' + (d.status === 'quitada' ? 'ok' : '') + '">' + esc(d.status) + '</span>'
      + '<span>' + esc(d.credor || '') + ' · ' + esc(d.categoria) + ' · total ' + brl(Number(d.valor_total_centavos))
      + ' · ' + pagas + '/' + parcelas.length + ' parcelas pagas</span>'
      + parcelas.map((p) => '<span>' + (p.paga_em ? '✅' : '⏳') + ' Parcela ' + p.numero + ' — ' + brl(Number(p.valor_centavos))
        + (p.vencimento ? ' · vence ' + p.vencimento : '')
        + (!p.paga_em ? ' <button class="btn mini" data-pagar-parcela="' + p.id + '">Dar baixa</button>' : '') + '</span>').join('')
      + '</div><button class="btn mini fantasma perigo" data-remover-divida="' + d.id + '">Excluir</button></article>';
  }).join('') : '<article class="item">Nenhuma dívida pendente. Parabéns! 🎉</article>';
}
$('#btn-nova-divida').addEventListener('click', async () => {
  const d = await abrirModal('Nova dívida / conta',
    '<label>Descrição<input name="descricao" required placeholder="Ex.: Conta de luz"></label>'
    + '<label>Credor / para quem deve<input name="credor" placeholder="Ex.: Enel, banco, loja..."></label>'
    + '<div class="duas"><label>Valor total (R$)<input name="valor" type="text" inputmode="decimal" required></label>'
    + '<label>Parcelas<input name="parcelas" type="number" min="1" max="60" value="1"></label></div>'
    + '<div class="duas"><label>Primeiro vencimento<input name="vencimento" type="date"></label>'
    + '<label>Categoria<select name="categoria">' + ['Moradia', 'Cartão de Crédito', 'Empréstimo', 'Serviços', 'Outros'].map((c) => '<option>' + c + '</option>').join('') + '</select></label></div>'
    + '<label>Observações<input name="observacoes"></label>');
  if (!d) return;
  const total = paraCentavos(d.valor), n = Math.max(1, parseInt(d.parcelas) || 1);
  if (total <= 0) { toast('Informe o valor total.'); return; }
  const { data: divida, error } = await sb.from('dividas').insert({
    casa_id: estado.casa.id, descricao: d.descricao.trim(), credor: d.credor || null,
    valor_total_centavos: total, vencimento: d.vencimento || null, categoria: d.categoria,
    parcelas_total: n, observacoes: d.observacoes || null, criado_por: estado.usuario.id,
  }).select().single();
  if (error) { toast(mensagemErro(error)); return; }
  const base = Math.floor(total / n);
  const parcelas = Array.from({ length: n }, (_, i) => {
    let venc = null;
    if (d.vencimento) { const dt = new Date(d.vencimento + 'T12:00'); dt.setMonth(dt.getMonth() + i); venc = dt.toISOString().slice(0, 10); }
    return { casa_id: estado.casa.id, divida_id: divida.id, numero: i + 1, valor_centavos: i === n - 1 ? total - base * (n - 1) : base, vencimento: venc };
  });
  const { error: erroParcelas } = await sb.from('dividas_parcelas').insert(parcelas);
  if (erroParcelas) { toast(mensagemErro(erroParcelas)); return; }
  toast('Dívida registrada com ' + n + ' parcela(s).'); await carregarTudo();
});
$('#lista-dividas').addEventListener('click', async (e) => {
  const remover = e.target.closest('[data-remover-divida]');
  if (remover) {
    if (!confirm('Excluir esta dívida e suas parcelas?')) return;
    const { error } = await sb.from('dividas').delete().eq('id', remover.dataset.removerDivida);
    if (error) toast(mensagemErro(error)); else await carregarTudo();
    return;
  }
  const pagar = e.target.closest('[data-pagar-parcela]'); if (!pagar) return;
  const parcela = estado.parcelas.find((p) => p.id === pagar.dataset.pagarParcela);
  const divida = estado.dividas.find((d) => d.id === parcela.divida_id);
  const opcoes = caixasAtivas().map((c) => '<option value="' + c.id + '">' + esc(c.emoji) + ' ' + esc(c.nome) + ' (' + brl(saldoDe(c.id)) + ')</option>').join('');
  if (!opcoes) { toast('Crie uma caixinha primeiro para dar baixa.'); return; }
  const d = await abrirModal('Baixa da parcela ' + parcela.numero,
    '<p class="sub">' + esc(divida?.descricao || '') + ' — <strong>' + brl(Number(parcela.valor_centavos)) + '</strong> saindo da caixinha escolhida.</p>'
    + '<label>Caixinha que paga<select name="caixinha">' + opcoes + '</select></label>');
  if (!d) return;
  const { data: mov, error } = await sb.from('movimentacoes').insert({
    casa_id: estado.casa.id, caixinha_id: d.caixinha, tipo: 'saida', valor_centavos: -Number(parcela.valor_centavos),
    descricao: 'Parcela ' + parcela.numero + ' — ' + (divida?.descricao || 'dívida'),
    referencia_tipo: 'parcela', referencia_id: parcela.id, criado_por: estado.usuario.id,
  }).select().single();
  if (error) { toast(mensagemErro(error)); return; }
  await sb.from('dividas_parcelas').update({ paga_em: new Date().toISOString(), caixinha_id: d.caixinha, movimentacao_id: mov.id }).eq('id', parcela.id);
  const restantes = estado.parcelas.filter((p) => p.divida_id === parcela.divida_id && !p.paga_em && p.id !== parcela.id).length;
  if (!restantes) await sb.from('dividas').update({ status: 'quitada' }).eq('id', parcela.divida_id);
  toast('Parcela paga! ✅'); await carregarTudo();
});

// ---------- histórico ----------
function historicoFiltrado() {
  const busca = $('#historico-busca').value.toLowerCase(), tipo = $('#historico-tipo').value;
  return estado.historico.filter((m) => {
    if (tipo === 'transferencia' && !m.tipo.startsWith('transferencia')) return false;
    if (tipo && tipo !== 'transferencia' && m.tipo !== tipo) return false;
    const caixa = estado.caixas.find((c) => c.id === m.caixinha_id);
    return ((m.descricao || '') + ' ' + (caixa?.nome || '')).toLowerCase().includes(busca);
  });
}
function renderHistorico() {
  const lista = historicoFiltrado();
  const entradas = lista.filter((m) => m.valor_centavos > 0).reduce((s, m) => s + Number(m.valor_centavos), 0);
  const saidas = -lista.filter((m) => m.valor_centavos < 0).reduce((s, m) => s + Number(m.valor_centavos), 0);
  $('#historico-resumo').textContent = 'Entradas ' + brl(entradas) + ' · Saídas ' + brl(saidas) + ' · Saldo do período ' + brl(entradas - saidas);
  const rotulos = { aporte: 'Aporte', saida: 'Saída', compra: 'Compra', transferencia_entrada: 'Transferência (entrada)', transferencia_saida: 'Transferência (saída)', ajuste: 'Ajuste' };
  $('#lista-historico').innerHTML = lista.length ? lista.map((m) => {
    const caixa = estado.caixas.find((c) => c.id === m.caixinha_id);
    return '<article class="item"><div class="info"><strong>' + esc(m.descricao || rotulos[m.tipo] || m.tipo) + '</strong>'
      + '<span>' + m.data + ' · ' + (rotulos[m.tipo] || m.tipo) + (caixa ? ' · ' + esc(caixa.emoji) + ' ' + esc(caixa.nome) : '') + '</span></div>'
      + '<strong class="' + (m.valor_centavos > 0 ? 'verde' : 'vermelho') + '">' + (m.valor_centavos > 0 ? '+' : '−') + brl(Math.abs(Number(m.valor_centavos))) + '</strong></article>';
  }).join('') : '<article class="item">Nenhuma movimentação registrada ainda.</article>';
}
$('#historico-busca').addEventListener('input', renderHistorico);
$('#historico-tipo').addEventListener('change', renderHistorico);
$('#btn-exportar').addEventListener('click', () => {
  const linhas = [['data', 'tipo', 'caixinha', 'descricao', 'valor_reais']];
  historicoFiltrado().forEach((m) => {
    const caixa = estado.caixas.find((c) => c.id === m.caixinha_id);
    linhas.push([m.data, m.tipo, caixa?.nome || '', (m.descricao || '').replace(/;/g, ','), (Number(m.valor_centavos) / 100).toFixed(2).replace('.', ',')]);
  });
  const blob = new Blob(['\ufeff' + linhas.map((l) => l.join(';')).join('\n')], { type: 'text/csv;charset=utf-8' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob); a.download = 'historico-casa.csv'; a.click();
  URL.revokeObjectURL(a.href);
});

// ---------- relatórios ----------
function renderRelatorios() {
  const ativas = caixasAtivas();
  const total = ativas.reduce((s, c) => s + saldoDe(c.id), 0);
  $('#rel-caixas').innerHTML = ativas.length ? ativas.map((c) => {
    const pct = total > 0 ? saldoDe(c.id) / total * 100 : 0;
    return '<div class="rel-linha"><span>' + esc(c.emoji) + ' ' + esc(c.nome) + '</span><strong>' + brl(saldoDe(c.id)) + ' (' + pct.toFixed(0) + '%)</strong></div>'
      + '<div class="barra"><i style="width:' + Math.max(0, Math.min(100, pct)) + '%;background:' + esc(c.cor) + '"></i></div>';
  }).join('') : '<p class="sub">Sem dados. Crie caixinhas para ver o gráfico.</p>';
  const dividasAbertas = estado.parcelas.filter((p) => !p.paga_em).reduce((s, p) => s + Number(p.valor_centavos), 0);
  const estoque = Math.round(estado.despensa.reduce((s, i) => s + Number(i.quantidade) * Number(i.preco_estimado_centavos), 0));
  const pedidosPendentes = estado.pedidos.filter((p) => ['pendente', 'em_andamento'].includes(p.status)).length;
  $('#rel-resumo').innerHTML = [
    ['Total em caixas', brl(total)], ['Total em dívidas a pagar', brl(dividasAbertas)],
    ['Saldo líquido', brl(total - dividasAbertas)], ['Valor em estoque', brl(estoque)],
    ['Pedidos pendentes', pedidosPendentes],
  ].map(([r, v]) => '<div class="rel-linha"><span>' + r + '</span><strong>' + v + '</strong></div>').join('');
  const porCategoria = {};
  estado.despensa.forEach((i) => { porCategoria[i.categoria] = (porCategoria[i.categoria] || 0) + 1; });
  $('#rel-despensa').innerHTML = Object.keys(porCategoria).length
    ? Object.entries(porCategoria).map(([c, n]) => '<div class="rel-linha"><span>' + esc(c) + '</span><strong>' + n + ' itens</strong></div>').join('')
    : '<p class="sub">Sem itens na despensa.</p>';
  const somaPct = ativas.reduce((s, c) => s + Number(c.porcentagem), 0);
  const saude = !ativas.length ? 0 : Math.max(0, Math.min(100, Math.round(100 - Math.abs(100 - somaPct) - (dividasAbertas > total && total > 0 ? 25 : 0))));
  $('#rel-saude').innerHTML = '<h2>' + saude + '%</h2><div class="barra"><i style="width:' + saude + '%"></i></div>'
    + '<p class="sub">' + (!ativas.length ? 'Crie caixas e defina porcentagens para ver sua saúde financeira.'
      : saude >= 80 ? 'Casa financeiramente saudável. 😌' : saude >= 50 ? 'No caminho, mas dá pra melhorar.' : 'Atenção: ajuste porcentagens e dívidas.') + '</p>';
}

iniciar();
