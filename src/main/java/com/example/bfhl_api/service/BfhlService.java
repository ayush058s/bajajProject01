package com.example.bfhl_api.service;

import com.example.bfhl_api.dto.ApiResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class BfhlService {

    @Value("${official.email:your_email@chitkara.edu.in}")
    private String email;

    @Value("${gemini.api.key:}")
    private String geminiKey;

    @Value("${ai.disabled:false}")
    private boolean aiDisabled;

    @Value("${gemini.model:gemini-pro}")
    private String geminiModel;

    private final RestTemplate restTemplate;
    private final ObjectMapper mapper = new ObjectMapper();

    private static final int MAX_LIST_SIZE = 500;
    private static final int MAX_FIB_N = 92; // safe for long results

    public BfhlService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    public String getEmail() {
        return email;
    }

    public ResponseEntity<ApiResponse<?>> process(Map<String, Object> body) {

        if (body == null || body.size() != 1) {
            return badRequest("Exactly one key is required");
        }

        String key = body.keySet().iterator().next();
        Object value = body.get(key);

        try {
            switch (key) {
                case "fibonacci": {
                    int n = toInt(value, "fibonacci must be an integer");
                    if (n < 0) throw new IllegalArgumentException("fibonacci must be non-negative");
                    if (n > MAX_FIB_N) throw new IllegalArgumentException("fibonacci too large");
                    return ok(fibonacci(n));
                }

                case "prime": {
                    List<Integer> nums = toIntList(value, "prime must be an integer array");
                    if (nums.isEmpty()) throw new IllegalArgumentException("prime array must not be empty");
                    return ok(primes(nums));
                }

                case "lcm": {
                    List<Integer> nums = toIntList(value, "lcm must be an integer array");
                    if (nums.isEmpty()) throw new IllegalArgumentException("lcm array must not be empty");
                    long result = lcm(nums);
                    return ok(result);
                }

                case "hcf": {
                    List<Integer> nums = toIntList(value, "hcf must be an integer array");
                    if (nums.isEmpty()) throw new IllegalArgumentException("hcf array must not be empty");
                    int result = hcf(nums);
                    return ok(result);
                }

                case "AI": {
                    String question = toStringValue(value, "AI must be a question string");
                    if (aiDisabled || geminiKey == null || geminiKey.isBlank()) {
                        return badRequest("AI key not configured or AI disabled");
                    }
                    String answer = aiAnswer(question);
                    return ok(answer);
                }

                default:
                    return badRequest("Invalid key");
            }
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        } catch (Exception e) {
            // unexpected -> internal server error
            return ResponseEntity
                    .status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ApiResponse<>(false, email, "Internal server error"));
        }
    }

    private ResponseEntity<ApiResponse<?>> ok(Object data) {
        return ResponseEntity.ok(new ApiResponse<>(true, email, data));
    }

    private ResponseEntity<ApiResponse<?>> badRequest(String msg) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>(false, email, msg));
    }

    // ----- validations / converters -----
    private int toInt(Object o, String errMsg) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (o instanceof String) {
            try {
                return Integer.parseInt((String) o);
            } catch (NumberFormatException ignored) {
            }
        }
        throw new IllegalArgumentException(errMsg);
    }

    @SuppressWarnings("unchecked")
    private List<Integer> toIntList(Object o, String errMsg) {
        if (!(o instanceof List)) throw new IllegalArgumentException(errMsg);
        List<?> raw = (List<?>) o;
        if (raw.size() > MAX_LIST_SIZE) throw new IllegalArgumentException("input list too large");
        List<Integer> out = new ArrayList<>(raw.size());
        for (Object item : raw) {
            if (item == null) throw new IllegalArgumentException(errMsg);
            if (item instanceof Number) {
                out.add(((Number) item).intValue());
            } else if (item instanceof String) {
                try {
                    out.add(Integer.parseInt((String) item));
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException(errMsg);
                }
            } else {
                throw new IllegalArgumentException(errMsg);
            }
        }
        return out;
    }

    private String toStringValue(Object o, String errMsg) {
        if (o == null) throw new IllegalArgumentException(errMsg);
        return o.toString().trim();
    }

    // ----- implementations -----
    private List<Long> fibonacci(int n) {
        List<Long> res = new ArrayList<>(Math.max(0, n));
        long a = 0, b = 1;
        for (int i = 0; i < n; i++) {
            res.add(a);
            long c = a + b;
            a = b;
            b = c;
        }
        return res;
    }

    private List<Integer> primes(List<Integer> nums) {
        return nums.stream()
                .filter(Objects::nonNull)
                .filter(i -> i >= 2)
                .filter(this::isPrime)
                .collect(Collectors.toList());
    }

    private boolean isPrime(int n) {
        if (n < 2) return false;
        if (n % 2 == 0) return n == 2;
        int limit = (int) Math.sqrt(n);
        for (int i = 3; i <= limit; i += 2)
            if (n % i == 0) return false;
        return true;
    }

    private int hcf(List<Integer> nums) {
        return nums.stream()
                .map(Math::abs)
                .reduce(this::gcd)
                .orElse(0);
    }

    private int gcd(int a, int b) {
        a = Math.abs(a);
        b = Math.abs(b);
        return b == 0 ? a : gcd(b, a % b);
    }

    private long lcm(List<Integer> nums) {
        long result = 1L;
        for (int v : nums) {
            if (v == 0) return 0L;
            long g = gcd((int) result, v);
            result = Math.floorDiv(result, g) * v;
            // simple overflow check
            if (result < 0 || result > Long.MAX_VALUE / 2) {
                throw new IllegalArgumentException("lcm overflow or too large");
            }
        }
        return result;
    }

    // ===== GEMINI AI =====
    private String aiAnswer(String question) {
        if (aiDisabled || geminiKey == null || geminiKey.isBlank()) {
            throw new IllegalArgumentException("AI key not configured or AI disabled");
        }

        String prompt = "Answer the following question in ONE word only.\nQuestion: " + question;
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModel + "gemini-pro:generateContent";

        Map<String, Object> body = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(
                                Map.of("text", prompt)
                        ))
                )
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(geminiKey); // use Authorization: Bearer <key>

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        ResponseEntity<Map> response;
        try {
            response = restTemplate.postForEntity(url, entity, Map.class);
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound e) {
            // explicit 404 -> model not available for this API version
            throw new IllegalArgumentException("AI model not found: check `gemini.model` and API version");
        } catch (org.springframework.web.client.HttpClientErrorException.Unauthorized e) {
            throw new IllegalArgumentException("AI key invalid or unauthorized");
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            throw new IllegalArgumentException("AI service returned client error: " + e.getStatusCode());
        } catch (org.springframework.web.client.RestClientException e) {
            throw new IllegalArgumentException("AI service unreachable: " + e.getMessage());
        }

        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalArgumentException("AI service error: " + response.getStatusCode());
        }

        try {
            String json = mapper.writeValueAsString(response.getBody());
            Pattern p = Pattern.compile("\"text\"\\s*:\\s*\"([^\"]+)\"");
            Matcher m = p.matcher(json);
            if (m.find()) {
                String raw = m.group(1).trim();
                String one = raw.split("\\s+")[0].replaceAll("[^\\p{Alnum}_-]", "");
                return one.isEmpty() ? raw : one;
            }
            throw new IllegalArgumentException("AI response parsing failed");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("AI response parsing error");
        }
    }
}