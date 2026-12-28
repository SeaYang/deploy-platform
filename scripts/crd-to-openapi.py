#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
将 Argo Rollouts 官方 install.yaml 中的 Rollout CRD 包装成 OpenAPI 3.0 文档，
供 openapi-generator-maven-plugin 生成 Java 实体类（deploy-platform 版，JDK 17 + openapi-generator 7.x）。

用法（三条命令，顺序执行；全部只在手动重新生成时运行，日常构建不触发）：
    python3 scripts/crd-to-openapi.py                    # 第 1 步：CRD -> OpenAPI（默认 v1.5.1）
    mvn -f deploy-backend/pom.xml -pl deploy-backend-service -Pgen-crd openapi-generator:generate   # 第 2 步：生成 Java 实体类
    python3 scripts/crd-to-openapi.py postprocess        # 第 3 步：替换辅助类型为 client-java 类型、剥离死代码

postprocess 做的事（全部确定性、幂等，重跑后 git diff 为空）：
    1. 删除本地生成的 IntOrString / V1ObjectMeta / V1ListMeta / V1LabelSelector / V1PodTemplateSpec，import 指向 client-java 同名类
    2. 剥离每个类末尾的死代码尾巴：openapiFields / openapiRequiredFields / validateJsonElement() /
       CustomTypeAdapterFactory / fromJson / toJson（它们只服务于生成器自带的 JSON.java，而项目全程走 client-java 的 Gson；
       其中对被替换类型的 validateJsonElement 调用也随之消失）
    3. 删除 JSON.java，清理随之无用的 import
    4. 去掉 @Generated 注解里的 comments = "Generator version: x.y.z"，避免升级生成器产生无意义 diff
    5. 给 Rollout / RolloutList 补 implements KubernetesObject / KubernetesListObject
    首次运行时对每一步的命中数做严格断言，生成器模板变化会立即失败而不是静默失效。

输入：manifests/argo-rollouts/<版本号>/install.yaml
输出：deploy-backend/deploy-backend-service/src/main/resources/crd/
        - rollouts.argoproj.io_v1alpha1.yaml   原样抽出的 CRD（单文档）
        - rollout-openapi.yaml                 OpenAPI 3.0 文档（插件 inputSpec）

只依赖 PyYAML。
"""
import copy
import re
import sys
from pathlib import Path

import yaml

PROJECT_ROOT = Path(__file__).resolve().parent.parent
SERVICE_DIR = PROJECT_ROOT / "deploy-backend" / "deploy-backend-service"
DEFAULT_VERSION = "v1.5.1"
CRD_NAME = "rollouts.argoproj.io"
GROUP = "argoproj.io"
VERSION = "v1alpha1"
KIND = "Rollout"
PLURAL = "rollouts"
INT_OR_STRING = "x-kubernetes-int-or-string"

MODEL_PACKAGE = "com.seayang.deploy.service.k8s.argo.rollouts.model"
MODEL_DIR = SERVICE_DIR / "src" / "main" / "java" / Path(*MODEL_PACKAGE.split("."))


def find_crd(docs, name):
    for d in docs:
        if d and d.get("kind") == "CustomResourceDefinition" and d["metadata"]["name"] == name:
            return d
    raise SystemExit(f"未找到 CRD {name}")


def rewrite_int_or_string(node):
    """把带 x-kubernetes-int-or-string 的属性改为 $ref IntOrString，返回改写次数。

    只拆掉描述"两种基本类型之一"的结构性关键字（anyOf/oneOf/type/format/int-or-string 本身），
    description / pattern / nullable 等保留，挂到 $ref 同级作为文档。
    """
    structural = ("anyOf", "oneOf", "allOf", "type", "format", INT_OR_STRING)
    count = 0
    if isinstance(node, dict):
        if node.get(INT_OR_STRING) is True:
            for k in structural:
                node.pop(k, None)
            node["$ref"] = "#/components/schemas/IntOrString"
            count += 1
            return count
        for v in node.values():
            count += rewrite_int_or_string(v)
    elif isinstance(node, list):
        for v in node:
            count += rewrite_int_or_string(v)
    return count


# CRD 里由 controller-gen 内联展开的 core/v1 结构。client-java 17.0.1 已有同名强类型类，
# 这里定点替换为 $ref，生成后由 postprocess 把本地类映射到 client-java（与 IntOrString 等同一机制）。
# 路径为 schema 内的 properties 链；值为 components.schemas 中的名字（须与 client-java 类名一致）。
CORE_TYPE_REFS = {
    ("spec", "selector"): "V1LabelSelector",
    # 整个 PodSpec 子树（CRD 内联了 42 个类的量）替换为 V1PodTemplateSpec；
    # 其内部的 imagePullSecrets / volumes 等随之成为 V1PodSpec 的强类型字段，不再需要单独处理。
    ("spec", "template"): "V1PodTemplateSpec",
}


def _set_path(schema, path, value):
    """按 properties/items 链定位并替换 schema 节点；路径不存在则抛错。"""
    node = schema
    walker = []
    for part in path:
        if part == "items":
            walker.append(("items",))
        else:
            walker.append(("properties", part))
    for i, keys in enumerate(walker):
        for k in keys:
            if k not in node:
                raise SystemExit(f"CORE_TYPE_REFS 路径不存在: {'/'.join(path[:i])} (缺 {k})，CRD 结构可能已变化")
            node = node[k]
    node.clear()
    node.update(value)


def replace_core_types(schema):
    """把内联的 core/v1 结构替换为 $ref 占位，返回替换次数。

    按路径深度降序执行：spec.template 整个子树被替换后，其内部的 imagePullSecrets 路径就不存在了，
    必须先处理深层路径。
    """
    for path, name in sorted(CORE_TYPE_REFS.items(), key=lambda kv: -len(kv[0])):
        _set_path(schema, path, {"$ref": f"#/components/schemas/{name}"})
    return len(CORE_TYPE_REFS)


def core_type_schemas():
    """为 CORE_TYPE_REFS 声明占位 schema。

    生成器对无属性的 `type: object` 会退化为 Object 而不生成类，所以必须给一个哑属性让它产出同名本地类；
    postprocess 随即删除该本地类并把 import 指向 client-java 的同名类，哑属性不会出现在任何调用方代码里。
    """
    return {
        name: {
            "type": "object",
            "description": f"Placeholder for io.kubernetes.client.openapi.models.{name}; replaced by postprocess.",
            "properties": {"placeholder": {"type": "string"}},
        }
        for name in CORE_TYPE_REFS.values()
    }


def ref(schema):
    return {"$ref": "#/components/schemas/" + schema}


def json_response(schema, description="OK"):
    return {
        "description": description,
        "content": {"application/json": {"schema": ref(schema)}},
    }


def param(name, where, required=True, schema=None):
    p = {"name": name, "in": where, "required": required}
    # OpenAPI 要求每个 parameter 必须有 schema 或 content；path 参数一律 string
    p["schema"] = schema or {"type": "string"}
    return p


def request_body(content_types):
    """构造 requestBody，content_types 为 {media_type: schema}。"""
    return {
        "requestBody": {
            "required": True,
            "content": {mt: {"schema": schema} for mt, schema in content_types.items()},
        }
    }


JSON_ROLLOUT = {"application/json": ref("Rollout")}
JSON_SCALE = {"application/json": ref("Scale")}
PATCH_ANY = {
    "application/json-patch+json": {"type": "array", "items": {"type": "object"}},
    "application/merge-patch+json": {"type": "object"},
    "application/strategic-merge-patch+json": {"type": "object"},
    "application/apply-patch+yaml": {"type": "string"},
}
PATCH_MERGE = {
    "application/merge-patch+json": {"type": "object"},
    "application/strategic-merge-patch+json": {"type": "object"},
}


def build_paths():
    ns_params = [param("namespace", "path")]
    name_params = ns_params + [param("name", "path")]
    list_query = [
        param("labelSelector", "query", False, {"type": "string"}),
        param("fieldSelector", "query", False, {"type": "string"}),
        param("resourceVersion", "query", False, {"type": "string"}),
        param("limit", "query", False, {"type": "integer", "format": "int32"}),
        param("continue", "query", False, {"type": "string"}),
        param("timeoutSeconds", "query", False, {"type": "integer", "format": "int32"}),
        param("watch", "query", False, {"type": "boolean"}),
        param("pretty", "query", False, {"type": "string"}),
    ]

    def op(op_id, summary, ok_schema, params=None, extra=None, created=False):
        responses = {"200": json_response(ok_schema)}
        if created:
            responses["201"] = json_response(ok_schema, "Created")
        o = {"operationId": op_id, "summary": summary, "responses": responses, "tags": [KIND]}
        if params:
            o["parameters"] = params
        if extra:
            o.update(extra)
        return o

    base = f"/apis/{GROUP}/{VERSION}"
    ns_path = base + "/namespaces/{namespace}/" + PLURAL
    item_path = ns_path + "/{name}"

    paths = {}
    paths[base + "/" + PLURAL] = {
        "get": op("listRolloutForAllNamespaces", "list Rollout (all namespaces)", "RolloutList", list_query),
    }
    paths[ns_path] = {
        "get": op("listNamespacedRollout", "list / watch Rollout", "RolloutList", ns_params + list_query),
        "post": op("createNamespacedRollout", "create Rollout", "Rollout", ns_params, request_body(JSON_ROLLOUT), created=True),
        "delete": op("deletecollectionNamespacedRollout", "delete collection of Rollout", "Status", ns_params + list_query),
    }
    paths[item_path] = {
        "get": op("readNamespacedRollout", "read Rollout", "Rollout", name_params),
        "put": op("replaceNamespacedRollout", "replace Rollout", "Rollout", name_params, request_body(JSON_ROLLOUT)),
        "patch": op("patchNamespacedRollout", "patch Rollout", "Rollout", name_params, request_body(PATCH_ANY)),
        "delete": op("deleteNamespacedRollout", "delete Rollout", "Status", name_params),
    }
    paths[item_path + "/status"] = {
        "get": op("readNamespacedRolloutStatus", "read Rollout status", "Rollout", name_params),
        "put": op("replaceNamespacedRolloutStatus", "replace Rollout status", "Rollout", name_params, request_body(JSON_ROLLOUT)),
        "patch": op("patchNamespacedRolloutStatus", "patch Rollout status", "Rollout", name_params, request_body(PATCH_MERGE)),
    }
    paths[item_path + "/scale"] = {
        "get": op("readNamespacedRolloutScale", "read Rollout scale", "Scale", name_params),
        "put": op("replaceNamespacedRolloutScale", "replace Rollout scale", "Scale", name_params, request_body(JSON_SCALE)),
        "patch": op("patchNamespacedRolloutScale", "patch Rollout scale", "Scale", name_params, request_body(PATCH_MERGE)),
    }
    return paths


def build_list_schema():
    return {
        "type": "object",
        "description": "RolloutList is a list of Rollout",
        "properties": {
            "apiVersion": {"type": "string", "description": f"APIVersion defines the versioned schema (always \"{GROUP}/{VERSION}\")."},
            "kind": {"type": "string", "description": "Kind is a string value representing the REST resource (always \"RolloutList\")."},
            "metadata": ref("V1ListMeta"),
            "items": {"type": "array", "items": ref("Rollout"), "description": "List of rollouts."},
        },
        "x-kubernetes-group-version-kind": {"group": GROUP, "version": VERSION, "kind": "RolloutList"},
    }


def build_list_meta_schema():
    # 与 client-java 的 V1ListMeta 字段保持一致；这里内联定义，避免跨文档引用
    return {
        "type": "object",
        "description": "ListMeta describes metadata that synthetic resources must have, including lists.",
        "properties": {
            "continue": {"type": "string", "description": "continue may be set if the user requested a limit in the list request."},
            "remainingItemCount": {"type": "integer", "format": "int64"},
            "resourceVersion": {"type": "string"},
            "selfLink": {"type": "string"},
        },
    }


def build_scale_schema():
    return {
        "type": "object",
        "description": "Scale (autoscaling/v1) for the Rollout scale subresource.",
        "properties": {
            "apiVersion": {"type": "string"},
            "kind": {"type": "string"},
            "metadata": ref("V1ObjectMeta"),
            "spec": {
                "type": "object",
                "properties": {
                    "replicas": {"type": "integer", "format": "int32"},
                },
            },
            "status": {
                "type": "object",
                "properties": {
                    "replicas": {"type": "integer", "format": "int32"},
                    "selector": {"type": "string"},
                },
            },
        },
        "x-kubernetes-group-version-kind": {"group": "autoscaling", "version": "v1", "kind": "Scale"},
    }


def build_object_meta_schema():
    return {
        "type": "object",
        "description": "ObjectMeta for the Scale subresource.",
        "properties": {
            "name": {"type": "string"},
            "namespace": {"type": "string"},
            "uid": {"type": "string"},
            "resourceVersion": {"type": "string"},
            "generation": {"type": "integer", "format": "int64"},
            "creationTimestamp": {"type": "string", "format": "date-time"},
            "labels": {"type": "object", "additionalProperties": {"type": "string"}},
            "annotations": {"type": "object", "additionalProperties": {"type": "string"}},
        },
    }


def build_int_or_string_schema():
    # oneOf [integer, string] 让生成器把引用处推断为独立的 IntOrString 类型（字段类型正确）；
    # 生成后由 postprocess() 把该本地类替换为 client-java 的 io.kubernetes.client.custom.IntOrString。
    return {
        "description": "IntOrString mirrors k8s.io/apimachinery/pkg/util/intstr.IntOrString: either an int32 or a string.",
        "oneOf": [{"type": "integer", "format": "int32"}, {"type": "string"}],
        INT_OR_STRING: True,
    }


def build_status_schema():
    return {
        "type": "object",
        "description": "Status (metav1) returned by delete operations.",
        "properties": {
            "apiVersion": {"type": "string"},
            "kind": {"type": "string"},
            "status": {"type": "string"},
            "message": {"type": "string"},
            "reason": {"type": "string"},
            "code": {"type": "integer", "format": "int32"},
        },
    }


def main():
    version = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_VERSION
    install_yaml = PROJECT_ROOT / "manifests" / "argo-rollouts" / version / "install.yaml"
    if not install_yaml.exists():
        raise SystemExit(f"文件不存在: {install_yaml}")

    with install_yaml.open(encoding="utf-8") as f:
        docs = list(yaml.safe_load_all(f))
    crd = find_crd(docs, CRD_NAME)
    v = next(x for x in crd["spec"]["versions"] if x["name"] == VERSION)

    out_dir = SERVICE_DIR / "src" / "main" / "resources" / "crd"
    out_dir.mkdir(parents=True, exist_ok=True)

    # 1. 原样保存 CRD 单文档
    crd_path = out_dir / f"{CRD_NAME}_{VERSION}.yaml"
    with crd_path.open("w", encoding="utf-8") as f:
        yaml.safe_dump(crd, f, allow_unicode=True, sort_keys=False)
    print(f"已写出 {crd_path.relative_to(PROJECT_ROOT)}")

    # 2. 包装成 OpenAPI 3.0
    rollout_schema = copy.deepcopy(v["schema"]["openAPIV3Schema"])
    n = rewrite_int_or_string(rollout_schema)
    # CRD 中 metadata 只是空壳 type: object（API Server 自动填充 ObjectMeta），改为引用 V1ObjectMeta 以获得强类型
    rollout_schema["properties"]["metadata"] = dict(ref("V1ObjectMeta"), description="Standard object metadata.")
    n_core = replace_core_types(rollout_schema)

    openapi = {
        "openapi": "3.0.3",
        "info": {
            "title": "Argo Rollouts",
            "version": f"{version} ({GROUP}/{VERSION})",
            "description": f"Generated from {CRD_NAME} in Argo Rollouts {version} install.yaml by scripts/crd-to-openapi.py.",
        },
        "paths": build_paths(),
        "components": {
            "schemas": {
                KIND: rollout_schema,
                "RolloutList": build_list_schema(),
                "Scale": build_scale_schema(),
                "V1ObjectMeta": build_object_meta_schema(),
                "V1ListMeta": build_list_meta_schema(),
                "IntOrString": build_int_or_string_schema(),
                "Status": build_status_schema(),
                **core_type_schemas(),
            }
        },
    }
    oa_path = out_dir / "rollout-openapi.yaml"
    with oa_path.open("w", encoding="utf-8") as f:
        yaml.safe_dump(openapi, f, allow_unicode=True, sort_keys=False, width=120)
    print(f"已写出 {oa_path.relative_to(PROJECT_ROOT)}")
    print(f"改写 {INT_OR_STRING}: {n} 处, 替换 core/v1 内联结构: {n_core} 处")
    print(f"paths: {len(openapi['paths'])} 条, schemas: {len(openapi['components']['schemas'])} 个")


# ---------------------------------------------------------------------------
# postprocess：把 openapi-generator 生成的几个"辅助类型"替换为 client-java 的现成类型
# ---------------------------------------------------------------------------
LOCAL_PKG = MODEL_PACKAGE

# 本地生成的类 -> client-java 中对应的类（删除本地文件并把 import 指过去）。
# 前三个是脚本自己声明的辅助类型；后三个是 CRD 内联的 core/v1 结构（见 CORE_TYPE_REFS）。
REPLACE_TYPES = {
    "IntOrString": "io.kubernetes.client.custom.IntOrString",
    "V1ObjectMeta": "io.kubernetes.client.openapi.models.V1ObjectMeta",
    "V1ListMeta": "io.kubernetes.client.openapi.models.V1ListMeta",
    "V1LabelSelector": "io.kubernetes.client.openapi.models.V1LabelSelector",
    "V1PodTemplateSpec": "io.kubernetes.client.openapi.models.V1PodTemplateSpec",
}

# openapi-generator 7.x 对被替换类型发出的校验调用：`Xxx.validateJsonElement(jsonObj.get("f"))`（6.x 时是
# validateJsonObject(getAsJsonObject)）。client-java 的类没有这个静态方法。
# 7.x 的这些调用全部位于 validateJsonElement() 方法体内，而该方法本身属于下方 DEAD_TAIL_START 之后的死代码尾巴，
# 会被整段剥离；这里仍保留匹配，用于首次运行时断言"生成器确实发出了这些调用"（模板变化即可发现）。
_VALIDATE_TYPES = "|".join(REPLACE_TYPES.keys())
VALIDATE_CALL = re.compile(
    r"[ \t]*(?:" + _VALIDATE_TYPES + r")\.validateJsonElement\(jsonObj\.get\(\"\w+\"\)\);\n"
)
# 生成器为每个模型类追加的"校验尾巴"：openapiFields / openapiRequiredFields / static{} /
# validateJsonElement() / CustomTypeAdapterFactory / fromJson() / toJson()。
# 这一段只被生成器自带的 JSON.java 使用，而项目全程走 client-java 的 apiClient.getJSON()，
# 因此是死代码；并且其中的必填校验会拒绝一切 CRD 未列出的字段（包括 x-kubernetes-preserve-unknown-fields
# 允许的字段），一旦被误接上反而有害。整段删除，类体止于最后一个业务方法。
DEAD_TAIL_START = "  public static HashSet<String> openapiFields;"


class PostprocessError(SystemExit):
    pass


def _fail(msg):
    raise PostprocessError(f"postprocess 失败: {msg}")


def strip_dead_tail(src, cls):
    """删除类末尾的死代码段，返回 (新源码, 是否命中)。"""
    if DEAD_TAIL_START not in src:
        return src, False
    i = src.index(DEAD_TAIL_START)
    # 回退吃掉紧挨着的前导空行 / Javadoc
    head = src[:i].rstrip()
    return head + "\n}\n", True


def strip_unused_imports(src):
    """删除只为死代码服务的 import；返回 (新源码, 删除数)。

    逐条顺序删除会在同一次调用里收敛不干净（删掉 Map.Entry 后 Map 才变成无引用），
    因此做成不动点迭代：每轮删除全部"类体已无引用"的候选，直到一轮零删除。
    """
    candidates = (
        "com.google.gson.TypeAdapterFactory",
        "com.google.gson.reflect.TypeToken",
        "com.google.gson.TypeAdapter",
        "com.google.gson.stream.JsonReader",
        "com.google.gson.stream.JsonWriter",
        "com.google.gson.JsonObject",
        "com.google.gson.JsonElement",
        "com.google.gson.JsonNull",
        "com.google.gson.Gson",
        "com.google.gson.GsonBuilder",
        "com.google.gson.JsonArray",
        "com.google.gson.JsonDeserializationContext",
        "com.google.gson.JsonDeserializer",
        "com.google.gson.JsonParseException",
        "com.google.gson.annotations.JsonAdapter",
        "java.lang.reflect.Type",
        "java.util.Map.Entry",
        "java.util.Map",
        "java.util.Set",
        "java.util.HashMap",
        "java.util.HashSet",
        "java.io.IOException",
        "java.util.Arrays",
        LOCAL_PKG.rsplit(".", 1)[0] + ".JSON",
    )
    n = 0
    progress = True
    while progress:
        progress = False
        for fqcn in candidates:
            imp = f"import {fqcn};\n"
            if imp not in src:
                continue
            body = code_only(src.replace(imp, ""))
            simple = fqcn.rsplit(".", 1)[-1]
            if not re.search(r"\b" + re.escape(simple) + r"\b", body):
                src = src.replace(imp, "")
                n += 1
                progress = True
    return src, n


def code_only(src):
    """去掉 Javadoc / 块注释 / 行注释，只留代码，用于判断符号是否真的被引用。"""
    src = re.sub(r"/\*.*?\*/", "", src, flags=re.S)
    src = re.sub(r"//[^\n]*", "", src)
    return src


def normalize_generated_annotation(src):
    """openapi-generator 7.x 仍输出 @javax.annotation.Generated(...)（含 comments = "Generator version: x.y.z"）。
    该注解由 client-java 传递依赖的 javax.annotation-api 1.3.2 提供，编译期可用，因此保留不改；
    但 comments 中带生成器版本号，升级生成器会产生无意义 diff，这里只把 comments 参数去掉。返回 (新源码, 是否命中)。"""
    pattern = re.compile(r'(@javax\.annotation\.Generated\(\s*value\s*=\s*"[^"]*")\s*,\s*comments\s*=\s*"[^"]*"\s*\)')
    new, n = pattern.subn(r"\1)", src)
    return new, n > 0


def postprocess():
    if not MODEL_DIR.exists():
        _fail(f"目录不存在，请先执行生成: {MODEL_DIR}")
    if not any(MODEL_DIR.glob("*.java")):
        _fail(f"{MODEL_DIR} 下没有 .java 文件，请先执行 mvn -Pgen-crd openapi-generator:generate")

    # 判断是否为"首次"后处理：本地辅助类还在就说明生成器刚跑过。
    # 幂等重跑时它们已被删除，计数断言跳过。
    first_run = any((MODEL_DIR / f"{n}.java").exists() for n in REPLACE_TYPES)

    # 生成器自带的 JSON.java 已通过 pom 的 supportingFiles=false 禁止生成；
    # 首次运行时若仍出现，说明配置未生效，此时模型尾巴里的 fromJson/toJson 会被保留、编译必然失败，直接报错。
    json_java = MODEL_DIR.parent / "JSON.java"
    if first_run and json_java.exists():
        _fail("生成器仍输出了 JSON.java，请检查 pom 中 gen-crd profile 的 supportingFiles=false 是否生效")
    json_removed = False
    if json_java.exists():
        json_java.unlink()
        json_removed = True

    removed_files = 0
    for name in REPLACE_TYPES:
        f = MODEL_DIR / f"{name}.java"
        if f.exists():
            f.unlink()
            removed_files += 1

    # 枚举要在删除辅助类之后，否则会读到已不存在的文件
    java_files = sorted(MODEL_DIR.glob("*.java"))

    changed = 0
    validate_calls_seen = 0
    validate_calls_left = 0
    import_removed = 0
    tail_removed = 0
    replaced_imports = 0
    annotation_normalized = 0
    for java in java_files:
        src = java.read_text(encoding="utf-8")
        orig = src
        for name, fqcn in REPLACE_TYPES.items():
            old = f"import {LOCAL_PKG}.{name};"
            replaced_imports += src.count(old)
            src = src.replace(old, f"import {fqcn};")
        # 先统计生成器对被替换类型发出的校验调用（它们位于死代码尾巴内），再剥离尾巴
        validate_calls_seen += len(VALIDATE_CALL.findall(src))
        src, hit = strip_dead_tail(src, java.stem)
        tail_removed += hit
        # 尾巴剥离后，代码区内不得再有对被替换类型的校验调用残留（否则编译必然失败）
        validate_calls_left += len(VALIDATE_CALL.findall(code_only(src)))
        src, n3 = strip_unused_imports(src)
        import_removed += n3
        src, hit2 = normalize_generated_annotation(src)
        annotation_normalized += 1 if hit2 else 0
        if src != orig:
            java.write_text(src, encoding="utf-8")
            changed += 1

    # 生成器会顺手建一个空的 auth/ 目录，删掉
    auth_dir = MODEL_DIR.parent / "auth"
    if auth_dir.exists() and not any(auth_dir.iterdir()):
        auth_dir.rmdir()

    # GenericKubernetesApi<ApiType extends KubernetesObject, ApiListType extends KubernetesListObject>
    # 要求模型实现这两个接口。生成器不知道这个约束，但生成的类已经具备全部方法
    # （getApiVersion/getKind/getMetadata/getItems），只需补上 implements 声明。
    impl_changed = 0
    for cls, iface, anchor_import in (
        ("Rollout", "KubernetesObject", "import io.kubernetes.client.openapi.models.V1ObjectMeta;"),
        ("RolloutList", "KubernetesListObject", "import io.kubernetes.client.openapi.models.V1ListMeta;"),
    ):
        java = MODEL_DIR / f"{cls}.java"
        if not java.exists():
            _fail(f"{cls}.java 不存在，生成器输出可能已变化")
        src = java.read_text(encoding="utf-8")
        if f"implements {iface}" in src:
            continue
        decl = f"public class {cls} {{"
        if decl not in src:
            _fail(f"{cls}.java 中找不到类声明 `{decl}`，生成器模板可能已变化")
        if anchor_import not in src:
            _fail(f"{cls}.java 中找不到锚点 import `{anchor_import}`")
        src = src.replace(decl, f"public class {cls} implements {iface} {{", 1)
        iface_fqcn = "io.kubernetes.client.common." + iface
        src = src.replace(anchor_import, f"import {iface_fqcn};\n" + anchor_import, 1)
        java.write_text(src, encoding="utf-8")
        impl_changed += 1

    # 首次运行的严格断言：任一为 0 即说明生成器模板变了、正则已失配
    if first_run:
        if removed_files != len(REPLACE_TYPES):
            _fail(f"应删除 {len(REPLACE_TYPES)} 个本地辅助类，实际删除 {removed_files} 个")
        if validate_calls_seen == 0:
            _fail("未匹配到任何对辅助类型的 validateJsonElement 调用，生成器的 pojo.mustache 可能已变化")
        if replaced_imports == 0:
            _fail("未替换任何本地辅助类 import，生成器的 import 结构可能已变化")
        if tail_removed != len(java_files):
            _fail(f"应剥离 {len(java_files)} 个类的死代码尾巴，实际 {tail_removed} 个")
        if validate_calls_left != 0:
            _fail(f"尾巴剥离后仍有 {validate_calls_left} 处对 client-java 类型的 validateJsonElement 调用残留，编译会失败")
        if impl_changed != 2:
            _fail(f"应为 Rollout/RolloutList 补充 2 个 implements 声明，实际 {impl_changed} 个")
        if json_removed:
            _fail("JSON.java 本应在首次断言前被拒绝，不应走到这里")

    print(f"删除本地类: {removed_files} 个, 修改文件: {changed} 个, "
          f"辅助类型校验调用(已随尾巴剥离): {validate_calls_seen} 处, 替换 import: {replaced_imports} 处, "
          f"剥离死代码尾巴: {tail_removed} 个, 清理 import: {import_removed} 行, "
          f"@Generated 去版本号: {annotation_normalized} 个, "
          f"JSON.java 存在: {'是' if json_removed else '否'}, 补充 implements 声明: {impl_changed} 个"
          f"{'' if first_run else '  [幂等重跑，跳过严格断言]'}")


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "postprocess":
        postprocess()
    else:
        main()
