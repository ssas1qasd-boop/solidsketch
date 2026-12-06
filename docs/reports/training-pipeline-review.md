# مراجعة خط تدريب Gemma 4 E2B لـ SolidSketch (قراءة بس، 2026-12-06)

المراجعة على `ai-agents-skills` عند commit `6545c19`. كل بند معاه ملف:سطر. **مؤكد** = شفته في الكود أو اللوج. **محتمل** = الكود بيسمح بيه بس ما اتقاسش.

## ملخص في 5 سطور
1. الهيكل كويس: الـ loss على الإجابة بس، وجمع الـ gradients في DDP مظبوط، والـ checkpoint بيتكتب كله مرة واحدة، والـ resume بيتأكد إن البيانات هي هي، وفيه gates للامتحان وللـ calibration، وفيه اختبار end-to-end على الإيموليتور.
2. أخطر حاجة لسه مفتوحة: الـ system prompt في التدريب جوه رسالة الـ user، لكن التطبيق بيبعته كـ `systemInstruction`. يعني الموديل بيشوف في التطبيق شكل غير اللي اتدرب عليه، والمراجعة اللي فاتت قالت كده ولسه ما اتصلحش.
3. نسخة الـ NPU المضغوطة (a16w8 + AOT + vision جاية من باندل Google) **مفيش أي قياس لدقتها**. calibration بـ 32 صف بس، ونسخة الـ QAIRT اللي بنعمل بيها compile مش مثبتة على النسخة اللي في التطبيق.
4. الـ eval بتاع stage 2 و3 هو هو الـ 150 دور بتوع المصنع (v1). مفيش ولا دور Zero-to-CAD بيتقاس، فمكسب stage 2 الأساسي مش باين في الأرقام.
5. GRPO: المكافأة بتقارن الإجابة بالإجابة الصح كنص/JSON، مش بتنفذ الهندسة. ومفيش checkpoints، و`done` بتطلع true حتى لو الوقت خلص قبل ما يكمّل، وطول الإجابة 192 أقصر من طول الـ eval اللي هو 256.

## المشاكل والثغرات

| # | الخطورة | المشكلة | الملف:السطر | مؤكد/محتمل |
|---|---|---|---|---|
| 1 | عالية | الـ system prompt في التدريب بيتلزق في أول رسالة الـ user (`systems[..] + "\n\n" + prompt`)، والتطبيق بيبعته كدور system حقيقي. Gemma 4 ليها دور system خاص بيها، فالـ tokens بتاعة الـ prompt في التطبيق مختلفة عن التدريب، وده بيأثر على stage 1 و2 و3 كلهم | `tools/train/mix.py:34`، `app/src/debug/java/com/solidsketchapp/app/ai/AiService.kt:142,207`، واتذكرت قبل كده في `docs/reports/training-skills-review.md` (جدول "مكان الـ system prompt") | الاختلاف مؤكد، وتأثيره على الدقة محتمل |
| 2 | عالية | نسخة الـ NPU: مفيش قياس للدقة بعد الـ quantization والـ compile. الـ held-out check بيشتغل بس في فرع الـ CPU (`elif`)، وفرع الـ NPU بيرفع الملف من غير أي score | `tools/train/export.sh:43-67` (مقارنة بـ `:68-72`) | مؤكد |
| 3 | عالية | calibration لـ static a16w8 بـ 32 صف بس (`SS_CALIB_N` الافتراضي)، وفيها رسايل الـ user بس، والـ decode 16 خطوة. نطاقات الـ activations وقت توليد الـ JSON ممكن ما تتغطاش | `tools/train/export.sh:53`، `tools/train/npu/calib.py:196`، `tools/train/export/npu.py:71` | الإعداد مؤكد، وخسارة الدقة محتملة |
| 4 | عالية | نسخ أدوات الـ NPU مش مثبتة (`ai-edge-litert[npu-sdk]` و`litert-torch` من غير نسخة). الـ AOT ممكن يطلع context binary بـ QAIRT 2.42، والتطبيق شايل QAIRT 2.52 و`litert-npu-runtime-qualcomm` 2.4.0. لو النسختين مختلفتين، الموديل ممكن ما يفتحش على الموبايل أو يرجع للـ CPU | `.github/workflows/train.yml:73,80`، `docs/ai/PIPELINE.md:18`، `docs/LICENSES.md:94,96` | عدم التثبيت مؤكد، والتعارض محتمل |
| 5 | عالية | الـ eval في كل المراحل = 150 دور من الـ eval بتاع dataset v1 (المصنع بس). الـ eval بتاع Zero-to-CAD بيترفع مع stage 2 بس الـ kernel ما بيستخدموش، فـ stage 2 بيتحكم عليه من غير ما نقيس المهارة الجديدة | `tools/train/kernel/train.py:49,65`، `tools/train/push.sh:121`، `tools/train/stage2.sh:90`، `tools/train/kernel/grpo.py:34,86` | مؤكد |
| 6 | متوسطة | مفيش test set نضيف: الـ 150 held-out بيتاخدوا من نفس الـ 240 عينة بتاعة اختبار الشات (`tests/ai/spot/chat.txt`)، ونفس العينات دي بتتستخدم في gate التصدير وفي المقارنة بين النسخ وفي الحكم النهائي. كده قرارات كتير بتتظبط على نفس العينات | `app/src/testDebug/java/com/solidsketchapp/app/ai/AiMistakeFactoryTest.kt:240,245`، `tools/train/export/score_export.py:91-92` | مؤكد |
| 7 | متوسطة | gate التصدير على 20 دور بس، وبيسمح بفرق 3 (يعني 15 %). الإحصاء هنا ضعيف، و150 دور نفسهم هامش خطأهم حوالي ±5.7 % عند 85 % | `tools/train/export/score_export.py:83`، `tools/train/export.sh:71` | مؤكد |
| 8 | متوسطة | GRPO: المكافأة بتقارن بالإجابة الصح بس (JSON leaves)، مفيش تنفيذ للهندسة، فهي "قابلة للتحقق" على مستوى النص بس، وأي إجابة صح بشكل تاني بتتعاقب | `tools/train/grpo/rewards.py:234-241` | مؤكد |
| 9 | متوسطة | ثغرة reward hacking: إجابة `{}` بتاخد format 0.5 + refs 0.5 (مفيش refs = 0.5 كاملة) = 1.0 من 3 مضمونة. ولو المجموعة كلها غلط، الإجابة الفاضية بتكسب | `tools/train/grpo/rewards.py:219-231` | الكود مؤكد، والأثر محتمل |
| 10 | متوسطة | GRPO `MAX_NEW=192`، والـ eval بيولّد 256. أي إجابة صح أطول من 192 token بتتقص، فبتخسر الـ format والـ match، وده بيزق الموديل للإجابات القصيرة | `tools/train/kernel/grpo.py:39,103,143` | الإعداد مؤكد، والأثر محتمل (طول الإجابات ما اتقاسش) |
| 11 | متوسطة | GRPO ما بيحفظش أي checkpoint (`save_strategy="no"`)، فلو الجلسة وقعت بيضيع كل حاجة. و`done = steps > 0` بتطلع true حتى لو وقف عند حد الوقت، فالتصدير بيكمّل على تدريب ناقص والـ cosine ما وصلش لآخره | `tools/train/kernel/grpo.py:146,154` | مؤكد |
| 12 | متوسطة | حساب الخطوات في GRPO: 1200 prompt على 4 prompts للخطوة = حوالي 300 خطوة، كل خطوة 16 إجابة بـ HF generate على T4، وكمان منحنى eval كل 40 خطوة على rank 0 بس. ممكن ما يخلصش في 6.3 ساعة. وفي اللوج `seen = steps*2` غلط (الصح steps×4) | `tools/train/kernel/grpo.py:38,122,142-144,155` | الحساب مؤكد، والوقت محتمل |
| 13 | متوسطة | GRPO `beta=0.0` (مفيش KL)، وأسئلة الـ howto مستبعدة من الـ prompts. ممكن الموديل ينسى إجابات النص الحر والسلوك اللي ما عليهوش مكافأة | `tools/train/kernel/grpo.py:119,143` | محتمل |
| 14 | متوسطة | `NUM_GEN=4` مجموعة صغيرة: لما الأربع إجابات ياخدوا نفس المكافأة الـ advantage بيبقى صفر ومفيش إشارة تعليم | `tools/train/kernel/grpo.py:39` | محتمل |
| 15 | متوسطة | `warmup_steps=0.05` (float). ده بيشتغل كنسبة بس في transformers الجديدة، والـ kernel بيعمل `pip -U` من غير نسخة، فلو النسخة قديمة الـ warmup ممكن يبقى صفر | `tools/train/kernel/grpo.py:17,142` | محتمل |
| 16 | متوسطة | fp16 على T4/P100: مفيش لوج للـ GradScaler (الـ scale أو الخطوات اللي اتعدّت) ولا وقف عند NaN. لو حصل overflow في Gemma، خطوات ممكن تتعدّى من غير ما حد يحس | `tools/train/kernel/train.py:82,235,290` | محتمل |
| 17 | متوسطة | الـ vision graft: الباندل بتاع Google بينزل من `resolve/main` من غير commit ولا sha256، ومفيش أي اختبار بصورة بعد الدمج (بيتشيك إن الأجزاء موجودة وبس). Google ممكن تغيّر الباندل أو الـ base checkpoint بتاعها يكون غير Kaggle `gemma-4-e2b-it/1` | `tools/train/export.sh:63`، `tools/train/export/add_vision.py:63-64` | عدم التثبيت مؤكد، والتوافق محتمل |
| 18 | متوسطة | التطبيق بيبعت صورة مع النص (`Content.ImageFile`)، والتدريب كله نص من غير صور. ده توزيع غير اللي الموديل اتدرب عليه | `AiService.kt:289`، `tools/train/mix.py:34` | الاختلاف مؤكد، والأثر محتمل |
| 19 | متوسطة | الـ sampler في التطبيق `samplerConfig = null` (الافتراضي بتاع الموديل، غالباً فيه sampling)، والـ eval greedy. فالأرقام اللي بنقيسها مش هي طريقة التشغيل في التطبيق (الـ regex grammar بيخفف ده جزئياً) | `AiService.kt:142,207`، `tools/train/kernel/train.py:197`، `tools/train/export/score_export.py:117` | الاختلاف مؤكد |
| 20 | متوسطة | نسخ مكتبات التدريب مش مثبتة (`pip -U transformers peft accelerate trl`). جلسة الـ resume ممكن تشتغل بنسخة غير الجلسة الأولى، وصعب نعيد نفس النتيجة | `tools/train/kernel/train.py:13`، `tools/train/kernel/grpo.py:17` | مؤكد |
| 21 | منخفضة | stage 2 ما فيهوش gate امتحان CS-4L60 زي `run.sh`، وصفوف الـ new kinds ما بتتشيكش (z2c-exam بس هو اللي بيتشيك) | `tools/train/stage2.sh:75-80` قصاد `tools/train/run.sh:35-37` | مؤكد |
| 22 | منخفضة | صفوف الـ replay بتتفلتر ضد eval بتاع Zero-to-CAD مش ضد eval v1 اللي بنقيس عليه. الـ split على مستوى العينة في المصنع بيحمي، بس الفلتر نفسه غلط | `tools/train/stage2_mix.py:84-85` | الكود مؤكد، والتسريب محتمل (احتماله ضعيف) |
| 23 | منخفضة | `full[:MAXLEN]` بيقص الإجابة وتوكن نهاية الدور لو المثال طويل، فالموديل بيتعلم إجابة ناقصة من غير توقف | `tools/train/kernel/train.py:179` | الكود مؤكد، والأثر محتمل |
| 24 | منخفضة | الدمج: stage 3 اتعلم على stage 2 متدمج في fp16 (`merge_and_unload`)، والتصدير بيدمج في dtype الملف (غالباً bf16). دقة bf16 أقل، فجزء من دلتا LoRA الصغيرة ممكن يضيع | `tools/train/kernel/grpo.py:78`، `tools/train/export/export.py:122` | محتمل |
| 25 | منخفضة | التطبيق بيشغّل الـ agents بتاريخ محادثة (`initialMessages`)، والتدريب كله دور واحد (`messages[:2]`). سطور الـ map بتبدأ context جديد فده مظبوط ليها، بس الـ agents مش متغطية | `AiService.kt:208`، `tools/train/kernel/train.py:177` | محتمل |
| 26 | منخفضة | التراخيص: مفيش صف لـ `litert-torch` و`ai-edge-quantizer` و`ai-edge-litert[npu-sdk]` (QAIRT، رخصة Qualcomm) و`litert-lm` بايثون وباندل Google للـ vision اللي بقى جوه ملفنا. وصف "Training mix" مكتوب فيه factory + DeepCAD بس، من غير Zero-to-CAD | `docs/LICENSES.md:122-129` | مؤكد |

## نقاط القوة
- **الـ loss على الإجابة بس**، ومعاها check إن الشات الكامل بيبدأ بالـ prompt بالظبط، فـ template التدريب متسق مع نفسه (`train.py:175-185`). وحساب الـ logits على جزء الإجابة بس بيوفر ذاكرة على T4.
- **DDP مظبوط رياضياً**: الـ gradients بتتجمع بـ all_reduce وكل rank بيعمل نفس خطوة الـ optimizer، وده عليه test (`train.py:121-131`، `tests/test_two_gpu.py`). والـ deadline بيتقرر على كل الـ ranks مع بعض (`train.py:132-135`).
- **الـ resume قوي**: بيحفظ الـ adapter والـ optimizer والـ scaler والمكان، والكتابة بتحصل مرة واحدة (`train.py:139-145`). والـ LR بيتحسب من رقم الخطوة (`:274-281`)، والـ `train_sig` بيمنع إنه يكمّل على بيانات تانية (`:242`).
- **الـ split على مستوى العينة** مش الدور (`AiMistakeFactoryTest.kt:245`). وفيه gates للامتحان: CS-4L60 (`run.sh:35-37`) وz2c-exam (`merge_turns.py:23`) والـ calibration (`calib.py:145-155`).
- **الـ base بيتقاس والـ adapter مقفول**، والنتيجة بتتحفظ بـ signature للـ eval set (`train.py:55-61,251-256`).
- **الدمج بالاسم في ملفات الـ safetensors** بيتفادى مشكلة إعادة تسمية `Gemma4ClippableLinear` (`export.py:116-123`)، وبيوقف لو فيه LoRA pair مالقاش الوزن بتاعه (`:171-173`).
- **gate على الملف المصدَّر نفسه** في نسخة الـ CPU (`score_export.py`)، واختبار شات end-to-end على الإيموليتور بنفس كود التطبيق.
- **التوثيق**: `PIPELINE.md` فيه تاريخ كل فشل وسببه، وفيه 23 test في `tools/train/tests/` لكل إصلاح.
- **replay بنسبة 25 %** من stage 1 ضد النسيان، وstage 2 بيبدأ من الـ adapter بتاع stage 1.

## نقاط الضعف
- القياس كله exact-match على مجموعة واحدة، ومفيش validation loss curve في الـ SFT، ومفيش فترات ثقة.
- مفيش قياس لأي خسارة بتحصل بعد التدريب (quantization، والـ graft، وطريقة الـ sampling في التطبيق). المرحلة الوحيدة اللي بتتقاس على الـ output النهائي هي CPU export على 20 دور.
- المراحل بتعتمد على بعضها (stage 3 بيدمج stage 2، والتصدير بيدمج الاتنين)، ومفيش اختبار بيثبت إن stage 3 اتدرب على نفس الأوزان اللي اتصدّرت.
- إعادة إنتاج النتيجة ضعيفة: مكتبات من غير نسخة في الـ kernels وأدوات الـ NPU.
- الـ pipeline ماشي بـ scheduled task بيعمل fix وre-dispatch كل ساعة. ده سريع، بس بيكبّر عدد التغييرات الصغيرة من غير review (`PIPELINE.md:3-6`).

## التوصيات بالترتيب
1. **نوحّد شكل الـ prompt بين التدريب والتطبيق** (بند 1). إيه: `mix.py` يكتب `[system, user, assistant]`، و`train.py` يحسب `prompt_ids` على `messages[:-1]`، وكمان test يقارن tokens الـ template بتاع HF بالـ template المحوَّل لـ minijinja جوه الـ `.litertlm`. ليه: ده أكبر فرق بين التدريب والاستخدام. المجهود: صغير لمتوسط. الملفات: `tools/train/mix.py`، `tools/train/kernel/train.py`، `tools/train/kernel/grpo.py:90`. (القرار للمالك: نطبّقه من stage 3 ولا نعيد stage 2.)
2. **نقيس دقة نسخة الـ NPU**. إيه: شاشة debug في التطبيق، أو plan، تشغّل أول 20 أو 50 دور held-out على الموبايل وتكتب score-export.json، ونحاول كمان نشغّل الـ quantized `.litertlm` (قبل الـ AOT) على CPU في CI. ليه: من غيرها مانعرفش الضغط بوّظ قد إيه. المجهود: متوسط. الملفات: `tools/train/export.sh:43-67`، `score_export.py`، `AiService.kt`.
3. **نثبت نسخة QAIRT** على النسخة اللي في التطبيق (2.52)، ونكتب نسخة الـ SDK في `.npu.json`. المجهود: صغير. الملفات: `.github/workflows/train.yml:80`، `tools/train/export/npu.py:90`.
4. **نقيس Zero-to-CAD**: نضيف 100 دور من eval بتاع z2c كـ score منفصل في الـ kernel، والـ 150 بتوع v1 يفضلوا زي ما هما. المجهود: صغير. الملفات: `tools/train/kernel/train.py:65,230`، `tools/train/push.sh:121`.
5. **نصلّح GRPO قبل التشغيل الكامل**:
   (أ) `save_strategy="steps"` مع resume، و`done` تبقى true بس لو خلّص كل الخطوات.
   (ب) `MAX_NEW` أكبر من أطول إجابة صح (نقيسها الأول)، وتساوي 256.
   (ج) `refs_reward` يبقى 0 لو الإجابة الصح فيها refs والإجابة ما فيهاش.
   (د) `beta` صغيرة (0.02–0.04) أو نحط howto في الـ eval عشان نشوف لو حصل نسيان.
   (هـ) لو الذاكرة تسمح، `NUM_GEN` = 8.
   المجهود: صغير. الملفات: `tools/train/kernel/grpo.py`، `tools/train/grpo/rewards.py`.
6. **مكافأة بتنفذ الهندسة** (على المدى الأبعد): نشغّل سطر الـ map في host JNI بتاع المصنع ونقارن الـ volume/bbox بالـ truth. ده اللي هيخلي GRPO "قابل للتحقق" بجد. المجهود: كبير. الملفات: `tools/train/grpo/rewards.py`، `scripts/host_jni.sh`.
7. **نثبت النسخ ونسجّلها**: `transformers` و`peft` و`accelerate` و`trl` بنسخ ثابتة في الـ kernels، ونكتب `pip freeze` في الـ output، والـ resume يوقف لو النسخة اتغيرت. المجهود: صغير. الملفات: `train.py:13`، `grpo.py:17`.
8. **نثبت باندل الـ vision**: نزّله من `resolve/<commit>` مع sha256، ونضيف smoke test بصورة واحدة على الملف بعد الدمج. المجهود: صغير لمتوسط. الملفات: `tools/train/export.sh:63`، `tools/train/export/add_vision.py`.
9. **calibration أكبر**: من 128 لـ 256 صف، وتكون conversations كاملة فيها الإجابة، وdecode أطول. المجهود: صغير، بس الوقت والذاكرة على الـ runner هيزيدوا. الملفات: `tools/train/export.sh:53`، `tools/train/npu/calib.py:196`، `npu.py:71`.
10. **test set نضيف**: نسيب جزء من العينات (أو عينات جديدة) ما يتستخدمش في أي gate ولا اختيار، ونقيس عليه في التقرير النهائي بس. ونكتب فترة ثقة جنب كل رقم. المجهود: متوسط. الملفات: `tests/ai/spot/chat.txt`، `tools/train/compare.py`.
11. **مراقبة fp16**: نسجّل `scaler.get_scale()` وعدد الخطوات اللي اتعدّت، ونوقف لو الـ loss بقى NaN 3 مرات. المجهود: صغير. الملفات: `train.py:290-297`.
12. **الـ sampler في التطبيق**: سطور الـ map تبقى greedy (`top_k=1`) زي الـ eval، أو نقيس الـ eval بنفس الـ sampler بتاع التطبيق. القرار للمالك. المجهود: صغير. الملف: `AiService.kt:207`.
13. **gates stage 2**: نضيف gate الامتحان CS-4L60، وفلتر الـ replay يبقى ضد eval v1. المجهود: صغير. الملفات: `tools/train/stage2.sh`، `tools/train/stage2_mix.py:84`.
14. **صفوف التراخيص** للأدوات والباندل وZero-to-CAD في التدريب. المجهود: صغير. الملف: `docs/LICENSES.md`.
15. **MAXLEN**: الصف اللي أطول من 3072 يتشال بدل ما يتقص. المجهود: صغير. الملف: `train.py:179,232`.

## المهارات المفيدة (ما اتشغلتش)
| المهارة | هتضيف إيه |
|---|---|
| `gemma-trainer` (`tools/train/skills/gemma-trainer`) | الـ chat template بتاع Gemma 4 ودور الـ system (بند 1)، وإعدادات LoRA والـ warmup، والتصدير لـ LiteRT |
| `trl-training` | إعدادات GRPOTrainer: الـ beta، والـ num_generations، والـ warmup كنسبة، والـ checkpoints والـ resume، وتصميم المكافآت (بنود 9–15) |
| `functiongemma-tuning` | شكل tool-calling الرسمي لـ Gemma والـ masking، مفيد لو قررنا نستخدم tokens الدوال بدل JSON الحر |
| `unsloth` | تدريب أسرع وذاكرة أقل على GPU واحد (P100/T4)، فممكن نكبّر `NUM_GEN` أو الـ batch، ومعاه حلول لمشاكل fp16 في Gemma. (مابيدعمش DDP بنفس الشكل) |
| `agentic-council:oracle-ai-evaluation` | تصميم الـ eval: test set نضيف، وفترات الثقة، والـ eval لكل domain (z2c)، ومطابقة sampler الـ eval مع التطبيق |
| `anthropic-skills:ml-fundamentals` | مراجعة الـ LR والخطوات والـ overfitting، ومنحنيات validation loss |
| `agentic-council:alchemist-ml-workflow` / `alchemist-pipeline-design` | إعادة إنتاج النتيجة (تثبيت النسخ، pip freeze، hashes للـ artifacts) وترتيب المراحل |
| `agentic-council:skeptic-failure-mode-analysis` | تحليل أعطال الـ pipeline اللي بيعيد نفسه (resume، حدود الوقت، الذاكرة) |
| `data:statistical-analysis` | هل فرق بين نسختين على 150 أو 20 دور حقيقي ولا مجرد noise |
| `claude-android-qa-plugin:android-emulator-qa` | تقوية اختبار الشات على الإيموليتور وقياس الموديل المصدَّر بنفس طريقة التطبيق |

ملاحظة: المالك قال قبل كده ما نستخدمش skills غير لما يطلب، فالقايمة دي اقتراح بس.
