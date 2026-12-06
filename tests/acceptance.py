"""Проверка контракта и контрольных фраз через работающий HTTP-сервис."""
import json
import os
import urllib.error
import urllib.parse
import urllib.request

base = os.getenv("TONE_URL", "http://127.0.0.1:18080/api/sentiment")
cases = {
    "positive": ["hello", "excellent service", "love the quality", "очень доволен", "сервис работает прекрасно", "спасибо"],
    "negative": ["terrible", "bad product", "broken package", "ужасный товар", "очень плохо", "разочарован"],
    "neutral": ["invoice number", "order date", "новая заявка", "номер товара", "режим", "xyz"],
}

def call(query):
    request = urllib.request.Request(base + query, headers={"Host": "tone.local"})
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        return error.code, {}

correct = 0
for label, phrases in cases.items():
    for phrase in phrases:
        code, body = call("?" + urllib.parse.urlencode({"text": phrase}))
        print(phrase, body, sep="  =>  ")
        assert code == 200 and body.get("sentiment") in cases, (phrase, code, body)
        correct += body["sentiment"] == label
for query in ["", "?text=", "?text=%20", "?text=" + "a" * 2049]:
    assert call(query)[0] == 400
print(f"HTTP 200: 18/18; совпадения с разметкой: {correct}/18; HTTP 400: 4/4")
assert correct >= 15
