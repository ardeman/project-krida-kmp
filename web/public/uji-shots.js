// Screenshot field on the tester report. Drop or pick up to four pictures;
// large ones are shrunk here so the relay's 1.5 MB cap still fits the set.
(function () {
  "use strict";

  var MAX_SHOTS = 4;
  // Each picture stays small enough that four of them fit under the relay's 1.5 MB cap.
  var TARGET = 320 * 1024;
  var MAX_TOTAL = 1400000;
  var MAX_SOURCE = 20 * 1024 * 1024;
  var MAX_EDGE = 1600;
  var MIN_EDGE = 480;

  var shots = [];
  var pending = 0;
  var chain = Promise.resolve();
  var input = null;
  var drop = null;
  var list = null;
  var err = null;
  var hint = null;
  var idleHint = "";
  var depth = 0;

  function en() {
    var root = document.documentElement;
    return root.lang === "en" || root.dataset.lang === "en";
  }

  function say(id, english) {
    return en() ? english : id;
  }

  function showErr(msg) {
    if (!err || !input) return;
    err.hidden = !msg;
    err.textContent = msg || "";
    input.classList.toggle("is-bad", !!msg);
    var face = drop && drop.querySelector(".uji-file__face");
    if (face) face.classList.toggle("is-bad", !!msg);
    if (msg) {
      input.setAttribute("aria-invalid", "true");
      input.setAttribute("aria-describedby", err.id);
    } else {
      input.removeAttribute("aria-invalid");
      input.setAttribute("aria-describedby", hint ? hint.id : "");
    }
  }

  function setPending(delta) {
    pending += delta;
    if (drop) drop.setAttribute("aria-busy", pending > 0 ? "true" : "false");
    if (hint) hint.textContent = pending > 0 ? say("Memperkecil gambar…", "Shrinking pictures…") : idleHint;
  }

  function total() {
    var n = 0;
    for (var i = 0; i < shots.length; i++) n += shots[i].file.size;
    return n;
  }

  function render() {
    if (!list) return;
    list.replaceChildren();
    shots.forEach(function (item, index) {
      var li = document.createElement("li");
      var img = document.createElement("img");
      img.src = item.url;
      img.alt = "";
      img.draggable = false;
      var rm = document.createElement("button");
      rm.type = "button";
      rm.textContent = "×";
      rm.setAttribute("aria-label", say("Hapus gambar " + (index + 1), "Remove picture " + (index + 1)));
      rm.addEventListener("click", function (event) {
        event.preventDefault();
        event.stopPropagation();
        URL.revokeObjectURL(item.url);
        shots.splice(index, 1);
        render();
        showErr("");
      });
      li.append(img, rm);
      list.appendChild(li);
    });
  }

  function messageFor(error) {
    var code = error && error.message;
    if (code === "huge") return say("Gambar itu terlalu besar untuk diperkecil.", "That picture is too large to shrink.");
    if (code === "large") return say("Gambar ini tidak bisa diperkecil sampai muat.", "This picture cannot be shrunk enough to fit.");
    return say("Gambar harus PNG, JPEG, atau WebP.", "Use a PNG, JPEG, or WebP picture.");
  }

  function paint(bitmap, edge, quality) {
    var longest = Math.max(bitmap.width || 0, bitmap.height || 0, 1);
    var scale = Math.min(1, edge / longest);
    var w = Math.max(1, Math.round((bitmap.width || 1) * scale));
    var h = Math.max(1, Math.round((bitmap.height || 1) * scale));
    var canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    var ctx = canvas.getContext("2d", { alpha: false }) || canvas.getContext("2d");
    if (!ctx) return Promise.resolve(null);
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = "high";
    ctx.fillStyle = "#ffffff";
    ctx.fillRect(0, 0, w, h);
    ctx.drawImage(bitmap, 0, 0, w, h);
    return new Promise(function (resolve) {
      canvas.toBlob(function (blob) { resolve(blob); }, "image/jpeg", quality);
    });
  }

  async function byteSize(blob) {
    if (!blob) return 0;
    try {
      var exact = (await blob.arrayBuffer()).byteLength;
      if (exact > 0) return exact;
    } catch (e) {}
    return blob.size || 0;
  }

  async function compressShot(file) {
    if (file.size > MAX_SOURCE) throw new Error("huge");
    if (file.type && file.type.indexOf("image/") !== 0) throw new Error("type");
    var bitmap;
    try {
      bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
    } catch (e) {
      try {
        bitmap = await createImageBitmap(file);
      } catch (e2) {
        throw new Error("type");
      }
    }
    try {
      // Always re-encode. A file from the photo library can report a small size and
      // still upload the full screenshot, which is often over 1.5 MB.
      var edge = MAX_EDGE;
      var quality = 0.8;
      var blob = null;
      var size = 0;
      for (var attempt = 0; attempt < 24; attempt++) {
        blob = await paint(bitmap, edge, quality);
        size = await byteSize(blob);
        if (size > 0 && size <= TARGET) break;
        if (quality > 0.46) quality = Math.round((quality - 0.12) * 100) / 100;
        else if (edge > MIN_EDGE) {
          edge = Math.max(MIN_EDGE, Math.round(edge * 0.7));
          quality = 0.7;
        } else break;
      }
      if (!blob || size <= 0 || size > TARGET) throw new Error("large");
      var base = String(file.name || "gambar").replace(/\.[^.]+$/, "").trim().slice(0, 40) || "gambar";
      var out = new File([blob], base + ".jpg", { type: "image/jpeg" });
      if (out.size <= 0 || out.size > TARGET) throw new Error("large");
      return out;
    } finally {
      if (bitmap.close) bitmap.close();
    }
  }

  async function consume(files) {
    var room = MAX_SHOTS - shots.length;
    if (room <= 0) {
      showErr(say("Paling banyak 4 gambar.", "At most 4 pictures."));
      return;
    }
    var extra = files.length > room;
    var batch = files.slice(0, room);
    var failed = "";
    try {
      for (var i = 0; i < batch.length; i++) {
        try {
          var shrunk = await compressShot(batch[i]);
          if (shrunk.size <= 0 || shrunk.size > TARGET || total() + shrunk.size > MAX_TOTAL) {
            failed = say("Gambar ini tidak bisa diperkecil sampai muat.", "This picture cannot be shrunk enough to fit.");
            continue;
          }
          shots.push({ file: shrunk, url: URL.createObjectURL(shrunk) });
          render();
        } catch (error) {
          failed = messageFor(error);
        }
      }
      if (!failed && extra) failed = say("Paling banyak 4 gambar.", "At most 4 pictures.");
      showErr(failed);
    } catch (error) {
      showErr(messageFor(error));
    }
  }

  function addIncoming(fileList) {
    var files = [];
    for (var i = 0; i < (fileList ? fileList.length : 0); i++) files.push(fileList[i]);
    if (!files.length) return;
    setPending(1);
    chain = chain.then(function () { return consume(files); }).finally(function () { setPending(-1); });
  }

  function hasFiles(transfer) {
    return transfer && transfer.types && Array.prototype.indexOf.call(transfer.types, "Files") !== -1;
  }

  function bind(nodes) {
    input = nodes.input;
    drop = nodes.drop;
    list = nodes.list;
    err = nodes.err;
    if (!input || !drop || !list || !err) return;
    hint = drop.querySelector(".uji-drop__hint");
    idleHint = hint ? hint.textContent : "";
    var face = drop.querySelector(".uji-file__face");

    input.addEventListener("change", function () {
      addIncoming(input.files);
      input.value = "";
    });
    if (face) {
      face.addEventListener("click", function (event) {
        var node = event.target && event.target.nodeType === 1 ? event.target : event.target && event.target.parentElement;
        if (!node || node === input || node.closest("button, li")) return;
        input.click();
      });
    }
    drop.addEventListener("dragenter", function (event) {
      if (!hasFiles(event.dataTransfer)) return;
      event.preventDefault();
      depth += 1;
      drop.classList.add("is-over");
    });
    drop.addEventListener("dragover", function (event) {
      if (!hasFiles(event.dataTransfer)) return;
      event.preventDefault();
      if (event.dataTransfer) event.dataTransfer.dropEffect = "copy";
    });
    drop.addEventListener("dragleave", function () {
      depth = Math.max(0, depth - 1);
      if (depth === 0) drop.classList.remove("is-over");
    });
    drop.addEventListener("drop", function (event) {
      if (!hasFiles(event.dataTransfer)) return;
      event.preventDefault();
      depth = 0;
      drop.classList.remove("is-over");
      addIncoming(event.dataTransfer.files);
    });
    document.addEventListener("dragover", function (event) {
      if (!hasFiles(event.dataTransfer)) return;
      event.preventDefault();
    });
    document.addEventListener("drop", function (event) {
      if (!hasFiles(event.dataTransfer)) return;
      event.preventDefault();
      depth = 0;
      drop.classList.remove("is-over");
    });
  }

  function clear() {
    while (shots.length) URL.revokeObjectURL(shots.pop().url);
    render();
    showErr("");
  }

  window.UjiShots = {
    bind: bind,
    add: addIncoming,
    files: function () {
      return shots.map(function (item) { return item.file; });
    },
    clear: clear,
    busy: function () { return pending > 0; },
  };
})();
